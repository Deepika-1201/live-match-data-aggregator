# Architecture (High-Level Design)

This document shows the system from the outside in: what talks to what, what each part is responsible for, how data flows, and why the main decisions were made. Class-level detail, the schema and the SQL are in [LLD.md](LLD.md). Requirements are in [PRD.md](PRD.md).

## 1. The idea in one paragraph

Providers deliver facts late, twice and out of order. The aggregator therefore never trusts arrival order or timestamps. Every fact carries a **version** given by its provider, and a fact is stored only if its version is higher than the one already stored for the same provider. That single idea makes ingestion **order-independent**: any ordering, duplication or replay of the same set of messages ends in the same stored state. Everything else in the design follows from it: retries are safe, a restart is safe, concurrency is safe, and the push and poll paths can share one piece of code.

One condition applies. Order-independence holds as long as a provider keeps its own contract: one content per version and one body per `deliveryId`. If a provider sends two different contents under the same snapshot tuple, the same ball revision or the same `deliveryId`, the first one to arrive is kept and the later one is ignored, exactly as the rules say ("not strictly newer", "equal revision", "same delivery").

## 2. System context

```mermaid
flowchart LR
    A["Provider A<br/>pushes webhooks"]
    B["Provider B<br/>is polled"]
    C["Client apps"]
    AGG["Aggregator<br/>one process"]
    DB[("SQLite file")]

    A -- "POST /webhooks/provider-a" --> AGG
    AGG -- "GET score and commentary<br/>every 1 s" --> B
    C -- "GET /matches/..." --> AGG
    AGG --- DB
```

| Interface | Direction | Protocol | Unreliability the aggregator must absorb |
|---|---|---|---|
| Provider A webhook | inbound | HTTP POST, JSON | retries, duplicates, reordering, delays, corrections |
| Provider B endpoints | outbound | HTTP GET, JSON | unchanged bodies, stale bodies, errors, slowness |
| Client read API | inbound | HTTP GET, JSON | none; it must simply always answer |
| Database | local | SQLite file | process crash, restart |

In this repository both providers are mocks, each a separate process: `mock-provider-a` and `mock-provider-b`. They share no code with the aggregator.

## 3. Building blocks

```mermaid
flowchart TB
    subgraph adapters ["Inbound adapters: provider formats stop here"]
        WH["ProviderAWebhookController<br/>POST /webhooks/provider-a"]
        POLL["PollScheduler, ProviderBPoller,<br/>ProviderBClient"]
    end
    subgraph ingestion ["Ingestion core"]
        ING["IngestionService<br/>one transaction per update"]
    end
    subgraph storage ["Storage: the rules, as SQL"]
        LEDGER["PushDeliveryLedger"]
        SNAP["ScoreSnapshotRepository"]
        COMM["CommentaryRepository"]
    end
    subgraph reading ["Read side"]
        API["MatchController<br/>GET /matches/..."]
        QRY["MatchQueryService<br/>precedence rule"]
    end
    CAT["MatchCatalog<br/>id mapping and precedence,<br/>from configuration"]
    DB[("SQLite, WAL mode")]

    WH -- "MatchUpdate + deliveryId" --> ING
    POLL -- "MatchUpdate" --> ING
    ING --> LEDGER
    ING --> SNAP
    ING --> COMM
    LEDGER --> DB
    SNAP --> DB
    COMM --> DB
    API --> QRY
    QRY --> SNAP
    QRY --> COMM
    ING -.-> CAT
    QRY -.-> CAT
    POLL -.-> CAT
```

| Block | Responsibility | Does not do |
|---|---|---|
| **Inbound adapters** | Know one provider's wire format. Validate it and convert it into the common `MatchUpdate`. The webhook also owns the response contract; the poller owns scheduling and error isolation. | Decide what wins. |
| **IngestionService** | Resolve the provider match id to the client match id. Run the delivery check, the snapshot write and the commentary writes in one transaction. | Know any wire format. |
| **Storage** | Hold the three rules as atomic SQL statements and return whether a write took effect. | Know about HTTP or providers' formats. |
| **Read side** | Pick, per match, which provider's stored view to serve, and shape the JSON. | Write anything. |
| **MatchCatalog** | Answer "which client match is this provider match?" and "in which order are this match's providers trusted?". Immutable, built from configuration at startup. | Store match data. |

Dependencies point one way: adapters to ingestion to storage, and API to read side to storage. The `domain` package (the common model) depends on nothing.

## 4. The three rules

| Rule | Applies to | Stored when | Otherwise |
|---|---|---|---|
| **Snapshot rule** | a provider's scoreboard for a match | there is none yet, or `(sequence, revision)` is strictly greater than the stored one | ignored |
| **Revision rule** | one ball of one provider | the ball is new, or `revision` is greater than the stored one | ignored |
| **Delivery rule** | one webhook delivery | `(provider, deliveryId)` has not been seen | the whole delivery is skipped |

Two properties matter:

1. **Each rule compares a provider only with itself.** Tables are keyed by provider, so Provider A's sequence 3 and Provider B's sequence 500 never meet.
2. **The snapshot and the commentary of one message are independent.** A late message whose snapshot is too old still contributes its ball. That is how the score stays current while a late ball still lands in its place.

## 5. Runtime views

### 5.1 Push: one webhook delivery

```mermaid
sequenceDiagram
    autonumber
    participant A as Provider A
    participant W as Webhook controller
    participant I as IngestionService
    participant D as SQLite

    A->>W: POST /webhooks/provider-a
    W->>W: read JSON, validate fields
    W->>I: ingestPush(update, deliveryId)
    I->>D: BEGIN IMMEDIATE
    I->>D: insert deliveryId into the ledger, unless present
    alt deliveryId was already there
        I->>D: COMMIT
        I-->>W: duplicate
    else first time this deliveryId is seen
        I->>D: write snapshot if strictly newer
        I->>D: write ball if revision is higher
        I->>D: COMMIT, flushed to disk
        I-->>W: processed, with what was applied
    end
    W-->>A: 200 OK
```

The `200` is sent after the commit. If anything fails before that, the provider gets a `5xx` or no answer and retries with the same `deliveryId`.

### 5.2 Poll: one cycle

```mermaid
sequenceDiagram
    participant S as PollScheduler
    participant P as ProviderBPoller
    participant B as Provider B
    participant I as IngestionService
    participant D as SQLite

    loop one second after the previous cycle ended
        S->>P: pollAll()
        P->>B: GET /provider/matches/b-match-1001/score
        alt 200 with a complete, valid body
            B-->>P: snapshot
            P->>I: ingestPoll(update)
            I->>D: write snapshot if strictly newer
        else error status, timeout or invalid body
            B-->>P: failure
            P->>P: record the failure, write nothing
        end
        Note over P,D: Then the same for /commentary, in its own transaction
    end
```

Score and commentary are fetched and applied separately. If one fails, the other is still applied.

### 5.3 Read: which provider is served

```mermaid
flowchart TD
    R["GET /matches/match-1001/score"] --> K{"Is the match id known?"}
    K -- "no" --> N["404 problem document"]
    K -- "yes" --> P1{"Does the first provider<br/>in the configured order<br/>have a stored snapshot?"}
    P1 -- "yes" --> S1["Serve it.<br/>source = that provider"]
    P1 -- "no" --> P2{"Does the next provider<br/>have one?"}
    P2 -- "yes" --> S2["Serve it.<br/>source = that provider"]
    P2 -- "no" --> S3["status scheduled,<br/>score null, source null"]
```

The commentary endpoint makes the same walk independently, asking "does this provider have at least one stored ball?". The two lists are never merged.

## 6. What happens when things go wrong

| Situation | What the aggregator does | What a client sees |
|---|---|---|
| Provider A retries a delivery | The ledger insert finds the `deliveryId`; nothing else runs. `200 duplicate`. | no change |
| An older snapshot arrives late | The snapshot is ignored; its ball is stored. | score unchanged; the ball appears in its sequence position |
| A correction arrives | A higher revision replaces the stored item or snapshot. | corrected text or score |
| A correction arrives twice, or an old revision arrives late | Not higher than stored, so ignored. | no change |
| Provider B returns the same body again | Every conditional write changes zero rows. | no change |
| Provider B returns a stale body with a fresh timestamp | The tuple is not newer, so it is ignored. Timestamps are not consulted. | no change |
| Provider B returns `503`, times out or is unreachable | The poll is skipped and recorded; nothing is written; the next cycle retries. | the last good state |
| Provider B returns a body that fails validation | Treated like an error; the whole response is dropped. | the last good state |
| The aggregator crashes before a commit | The transaction never happened. The provider retries. | the state before that delivery |
| The aggregator crashes after a commit, before the `200` | The retry is a duplicate. | the state after that delivery, once |
| The aggregator restarts | State is read from the file; the poller catches up from Provider B's full state. | the same data as before |
| The primary provider goes silent | Its last good data keeps being served. No automatic failover. | the primary's last good state |
| Two updates for one match arrive at the same instant | Writers queue for SQLite's write lock; each write is a compare-and-set. | the result the rules define, in every interleaving |

## 7. Decisions

| # | Decision | Alternatives considered | Why this one |
|---|---|---|---|
| 1 | Enforce the rules as atomic conditional SQL | Read the stored version in Java, compare, then write | A read-then-write can lose an update under concurrency unless it is locked correctly. One statement cannot. It also keeps working unchanged on PostgreSQL. |
| 2 | SQLite | PostgreSQL in Docker; an in-memory map with a file dump | SQLite gives real transactions and durability with nothing to install. A map would need its own crash safety. PostgreSQL adds a dependency the scope does not need. |
| 3 | One ingestion service for both paths | Separate push and poll logic | The rules must be identical on both paths. Having them once makes that true by construction. |
| 4 | Store each provider's view separately; choose at read time | Merge into one row at write time | Keeping both views loses nothing, makes a change of primary a configuration change, and makes it impossible to compare sequences across providers by accident. |
| 5 | Configured primary with fallback only when the primary has no data | Newest-wins across providers; automatic failover | Cross-provider "newest" needs comparable versions, which do not exist. A configured primary is deterministic and explainable. |
| 6 | Acknowledge the webhook after commit | Acknowledge, then process asynchronously | A message acknowledged before it is durable is lost if the process dies. With one match, synchronous processing costs a few milliseconds. |
| 7 | Keep only the latest state | Append-only event log plus projection | No requirement reads history. The latest state is all the read API needs. |
| 8 | Match catalog in configuration | Catalog tables in the database | One match and two providers. Configuration cannot drift from a second copy in the database. `MatchCatalog` is the seam for moving it later. |
| 9 | No cache | In-memory cache of responses | Reads are local key lookups. A cache would add invalidation and save nothing measurable. |
| 10 | Scripted, data-driven mocks | Random generators with a seed | The assignment requires determinism. A scenario file is also readable: the reviewer can see exactly what will be sent. |

## 8. Quality attributes

| Attribute | How the design delivers it |
|---|---|
| **Correctness under disorder** | Version rules instead of arrival order. Verified by the worked-example test and by replaying scenario files. |
| **Durability** | One transaction per update, flushed to disk before the acknowledgement. |
| **Consistency** | The ledger row and a delivery's effects are committed together. Readers see only committed state. |
| **Read availability** | WAL mode: reads do not wait for the writer. A failing provider changes no stored state. |
| **Determinism** | Nothing depends on wall-clock time or randomness. The mocks derive timestamps from a scenario clock. |
| **Observability** | One log line per delivery and per effective poll; a failure streak logged once and again on recovery; `GET /matches/{id}/providers` shows each provider's stored state and poll health. |
| **Changeability** | Provider formats are confined to the adapters; storage to three classes; precedence to one method. |

## 9. Deployment view

Three local JVM processes and one file.

| Process | Listens on | Talks to | State |
|---|---|---|---|
| `aggregator.jar` | 8080 | Provider B over HTTP; `./data/aggregator.db` | the SQLite file |
| `mock-provider-b.jar` | 8081 | nobody | in memory: which frame is current |
| `mock-provider-a.jar` | nothing | the aggregator's webhook | none; it runs and exits |

The same three processes run as containers with `docker compose up`: one `Dockerfile` with a build stage and one target per component, and `compose.yaml`, where the aggregator reaches the mock by its service name and keeps the SQLite file in a named volume.

## 10. Evolution path

What changes as the load grows, in the order the limits would be reached.

| Stage | Limit reached | Change |
|---|---|---|
| Tens of matches | one poller thread polling sequentially | parallel polling with a bounded pool and per-provider rate limits; skip unchanged bodies |
| Hundreds of matches | one SQLite writer | PostgreSQL with the same statements |
| Several instances | every instance would poll | a leader or per-match leases for the poller; the webhook needs no change |
| Bursty providers | synchronous work inside the webhook request | append to a durable log partitioned by match, apply from workers |
| Heavy read traffic | every read hits the database | versioned `ETag` and a short CDN TTL; a cached served view per match; push updates to clients over SSE or WebSocket |
| Production operation | no metrics, no auth | ingest lag, ignored and duplicate counts, poll failure rate, provider freshness; HMAC on the webhook; ledger retention |

## 11. Known limits

- No automatic failover: a silent primary keeps being served from its last good state.
- No history of corrections.
- The delivery ledger grows without bound.
- Commentary is returned whole, without pagination.
- No authentication on any endpoint.
- One machine: SQLite is a local file.
