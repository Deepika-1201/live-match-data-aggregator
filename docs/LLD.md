# Low-Level Design

This document describes the code: packages, classes, the schema, the exact SQL, the API contracts, and where to make each likely change. The big picture is in [ARCHITECTURE.md](ARCHITECTURE.md); the reasons behind the decisions are in [DESIGN.md](../DESIGN.md).

All paths in sections 1 to 8 are relative to `aggregator/src/main/java/com/livematch/aggregator/`.

## 1. Packages and dependency rule

```
domain/     the common internal model. Depends on nothing.
catalog/    which provider match is which client match; provider precedence.
store/      SQL. The three rules live here.
ingest/     IngestionService: one transaction per update.
  push/     Provider A adapter: webhook, wire format, response.
  poll/     Provider B adapter: HTTP client, wire format, poller, scheduler, poll health.
query/      read side: the precedence rule and the response records.
api/        client read endpoints and error responses.
config/     typed configuration, SQLite setup, clock.
```

**Rule:** dependencies point inwards and downwards only.

- `ingest/push` and `ingest/poll` depend on `ingest`, `catalog` and `domain` (and on `config` for their settings). They do not depend on `store`.
- `ingest` depends on `store`, `catalog` and `domain`.
- `api` depends on `query`; `query` depends on `store`, `catalog`, `domain`, and reads poll health from `ingest/poll` for the diagnostics endpoint.
- `store` depends on `domain` only. `domain` depends on nothing.

A provider's JSON field names appear only inside that provider's adapter package. Past `toMatchUpdate()` the code is provider-agnostic.

## 2. Classes

### domain

| Class | Kind | Responsibility |
|---|---|---|
| `Provider` | enum | `PROVIDER_A("provider-a")`, `PROVIDER_B("provider-b")`. `id()` is the value used in JSON and in the database. |
| `MatchStatus` | enum | The five statuses. `fromWireValue` rejects anything else, which is what makes an unknown status a validation failure. |
| `ScoreSnapshot` | record | `sequence, revision, status, innings, runs, wickets, overs, providerTime`. |
| `CommentaryItem` | record | `ballId, sequence, revision, innings, over, ball, text, providerTime`. |
| `MatchUpdate` | record | `provider, providerMatchId, snapshot (nullable), commentary (list)`. The single input type of ingestion. |

### catalog

| Class | Responsibility |
|---|---|
| `MatchCatalog` | Built once from `AggregatorProperties`. `find(matchId)`, `resolve(provider, providerMatchId)`, `linksFor(provider)`, `matches()`. Rejects contradictory configuration at startup. Immutable, so thread-safe. |
| `Match` | `id, title, links` where `links` is in precedence order. |
| `ProviderLink` | `matchId, provider, providerMatchId, precedence` (1 = primary). |

### store

| Class | Responsibility |
|---|---|
| `ScoreSnapshotRepository` | `applyIfNewer(...)` is the snapshot rule. `find`, `findAll` for reads. |
| `CommentaryRepository` | `applyIfNewerRevision(...)` is the revision rule. `findInDisplayOrder`, `count` for reads. |
| `PushDeliveryLedger` | `recordIfFirst(...)` is the delivery rule. |
| `StoredSnapshot`, `StoredCommentaryItem` | A stored row: the domain record plus `appliedAt`. |
| `SqlTime` | Instants to and from ISO-8601 text. |

### ingest

| Class | Responsibility |
|---|---|
| `IngestionService` | `ingestPush(update, deliveryId)` and `ingestPoll(update)`. Both call the private `apply`, which resolves the match and runs one transaction. |
| `IngestResult` | `matchId, duplicateDelivery, snapshot outcome, commentaryApplied, commentaryIgnored`. |
| `Outcome` | `APPLIED`, `IGNORED`, `ABSENT`. |
| `UnknownProviderMatchException` | The provider match id is not in the catalog. |
| `push/ProviderAWebhookController` | `POST /webhooks/provider-a`. Validates, converts, ingests, logs, answers. |
| `push/ProviderAEvent` | Provider A's wire format with validation annotations; `toMatchUpdate()`. |
| `push/WebhookAck` | The `200` response body. |
| `push/InvalidEventException` | The event carries neither snapshot nor commentary. |
| `poll/ProviderBClient` | `fetchScore`, `fetchCommentary`. Returns only a `200` with a complete, valid body for the requested match; everything else is a `ProviderFetchException`. |
| `poll/ProviderBPayloads` | Provider B's wire formats with validation annotations; `toMatchUpdate()`. |
| `poll/ProviderBPoller` | `pollAll()`: for each match Provider B feeds, score then commentary, each isolated in its own try/catch. Never throws. |
| `poll/PollScheduler` | Starts `pollAll` on a fixed delay once the application is ready, unless polling is disabled. |
| `poll/PollHealthRegistry` | In-memory record of the latest attempts per `(match, provider, resource)`. |

### query and api

| Class | Responsibility |
|---|---|
| `query/MatchQueryService` | Builds every read response. `fromFirstProviderWithData` is the precedence rule. |
| `query/MatchViews` | The response records. Field order is JSON field order. |
| `query/MatchNotFoundException` | Unknown client match id. |
| `api/MatchController` | The five `GET` endpoints. |
| `api/ApiExceptionHandler` | Maps exceptions to RFC 9457 problem documents. |

### config

| Class | Responsibility |
|---|---|
| `AggregatorProperties` | Everything under `aggregator.*`, validated at startup. |
| `DatabaseConfig` | Creates the SQLite connection pool and sets the four settings the design relies on. |
| `ClockConfig` | One injectable `Clock`. |

```mermaid
classDiagram
    direction LR

    class ProviderAWebhookController {
        +receive(ProviderAEvent) WebhookAck
    }
    class PollScheduler {
        +start()
    }
    class ProviderBPoller {
        +pollAll()
    }
    class ProviderBClient {
        +fetchScore(providerMatchId) ScoreResponse
        +fetchCommentary(providerMatchId) CommentaryResponse
    }
    class PollHealthRegistry {
        +recordSuccess(key, at) int
        +recordFailure(key, at, error) int
    }
    class IngestionService {
        +ingestPush(MatchUpdate, deliveryId) IngestResult
        +ingestPoll(MatchUpdate) IngestResult
    }
    class MatchCatalog {
        +find(matchId) Match
        +resolve(provider, providerMatchId) ProviderLink
        +linksFor(provider) List
    }
    class PushDeliveryLedger {
        +recordIfFirst(provider, deliveryId, matchId, at) boolean
    }
    class ScoreSnapshotRepository {
        +applyIfNewer(matchId, provider, snapshot, at) boolean
        +find(matchId, provider) StoredSnapshot
        +findAll() List
    }
    class CommentaryRepository {
        +applyIfNewerRevision(matchId, provider, item, at) boolean
        +findInDisplayOrder(matchId, provider) List
        +count(matchId, provider) int
    }
    class MatchQueryService {
        +listMatches() MatchList
        +match(matchId) MatchDetail
        +score(matchId) ScoreDetail
        +commentary(matchId) Commentary
        +providers(matchId) ProviderStates
    }
    class MatchController

    ProviderAWebhookController --> IngestionService
    PollScheduler --> ProviderBPoller
    ProviderBPoller --> ProviderBClient
    ProviderBPoller --> IngestionService
    ProviderBPoller --> PollHealthRegistry
    ProviderBPoller --> MatchCatalog
    IngestionService --> MatchCatalog
    IngestionService --> PushDeliveryLedger
    IngestionService --> ScoreSnapshotRepository
    IngestionService --> CommentaryRepository
    MatchController --> MatchQueryService
    MatchQueryService --> MatchCatalog
    MatchQueryService --> ScoreSnapshotRepository
    MatchQueryService --> CommentaryRepository
    MatchQueryService --> PollHealthRegistry
```

## 3. Data model

Schema file: `aggregator/src/main/resources/schema.sql`. It runs on every start; every statement is `CREATE ... IF NOT EXISTS`.

```mermaid
erDiagram
    SCORE_SNAPSHOTS {
        TEXT match_id PK
        TEXT provider PK
        INTEGER sequence
        INTEGER revision
        TEXT status
        INTEGER innings
        INTEGER runs
        INTEGER wickets
        TEXT overs
        TEXT provider_time
        TEXT applied_at
    }
    COMMENTARY_ITEMS {
        TEXT match_id PK
        TEXT provider PK
        TEXT ball_id PK
        INTEGER sequence
        INTEGER revision
        INTEGER innings
        INTEGER over_number
        INTEGER ball_number
        TEXT text
        TEXT provider_time
        TEXT applied_at
    }
    PUSH_DELIVERIES {
        TEXT provider PK
        TEXT delivery_id PK
        TEXT match_id
        TEXT received_at
    }
```

The tables have no foreign keys between them: each is a self-contained record of what one provider said, and the match catalog lives in configuration.

| Invariant | What guarantees it |
|---|---|
| At most one snapshot per provider per match | primary key `(match_id, provider)` |
| The stored snapshot version never decreases | the `WHERE` clause of `applyIfNewer` |
| At most one row per ball per provider | primary key `(match_id, provider, ball_id)` |
| A ball's stored revision never decreases | the `WHERE` clause of `applyIfNewerRevision` |
| A delivery is applied at most once | primary key `(provider, delivery_id)` and the transaction in `IngestionService` |
| A row of one provider is never compared with another provider's | `provider` is part of every key and of every `WHERE` |
| `status` is one of five values, `revision >= 1` | `CHECK` constraints, as a second line of defence behind input validation |

Index `idx_commentary_display_order (match_id, provider, sequence, ball_id)` serves the commentary read in order, with `ball_id` as a deterministic tie-breaker.

Timestamps are ISO-8601 text in UTC. `provider_time` is the provider's `occurredAt` or `asOf`; `applied_at` is the aggregator's clock, truncated to milliseconds. No statement orders or filters by either.

## 4. Core logic

### 4.1 Snapshot rule: `ScoreSnapshotRepository.applyIfNewer`

```sql
INSERT INTO score_snapshots
    (match_id, provider, sequence, revision, status, innings, runs, wickets, overs, provider_time, applied_at)
VALUES
    (:matchId, :provider, :sequence, :revision, :status, :innings, :runs, :wickets, :overs, :providerTime, :appliedAt)
ON CONFLICT (match_id, provider) DO UPDATE SET
    sequence = excluded.sequence, revision = excluded.revision, status = excluded.status,
    innings = excluded.innings, runs = excluded.runs, wickets = excluded.wickets,
    overs = excluded.overs, provider_time = excluded.provider_time, applied_at = excluded.applied_at
WHERE (excluded.sequence, excluded.revision) > (score_snapshots.sequence, score_snapshots.revision)
```

- No row: insert. One row changed.
- Row exists and the incoming tuple is greater, compared left to right: update. One row changed.
- Otherwise: nothing. Zero rows changed.

The method returns `rowsChanged == 1`. `excluded` is SQL's name for the row that was proposed for insertion. The row-value comparison `(a, b) > (c, d)` is exactly "strictly newer, comparing sequence first".

### 4.2 Revision rule: `CommentaryRepository.applyIfNewerRevision`

The same shape on `commentary_items` with conflict target `(match_id, provider, ball_id)` and:

```sql
WHERE excluded.revision > commentary_items.revision
```

### 4.3 Delivery rule: `PushDeliveryLedger.recordIfFirst`

```sql
INSERT INTO push_deliveries (provider, delivery_id, match_id, received_at)
VALUES (:provider, :deliveryId, :matchId, :receivedAt)
ON CONFLICT (provider, delivery_id) DO NOTHING
```

Returns `rowsInserted == 1`: `true` the first time, `false` for a repeat.

### 4.4 One update: `IngestionService.apply`

```
link = catalog.resolve(provider, providerMatchId)        // else UnknownProviderMatchException
now  = clock.instant(), truncated to milliseconds

in one transaction:
    if deliveryId != null and not ledger.recordIfFirst(provider, deliveryId, matchId, now):
        return duplicate                                  // nothing else runs

    snapshotOutcome = ABSENT
    if update.snapshot != null:
        snapshotOutcome = snapshots.applyIfNewer(...) ? APPLIED : IGNORED

    applied = 0
    for each item in update.commentary:
        if commentary.applyIfNewerRevision(...): applied++

    return processed(snapshotOutcome, applied, total - applied)
```

The snapshot and each commentary item are judged independently. That is why a late delivery can have `snapshot = IGNORED` and `commentary = APPLIED`.

### 4.5 Precedence: `MatchQueryService.fromFirstProviderWithData`

```java
for (ProviderLink link : match.links()) {           // already in precedence order
    Optional<T> data = dataOf.apply(link.provider());
    if (data.isPresent()) {
        return data;
    }
}
return Optional.empty();
```

It is called with "this provider's stored snapshot" for the score endpoints, and with "this provider's balls, if it has any" for the commentary endpoint. The match list uses the same method over one `findAll()` query, so listing does not run one query per match.

### 4.6 One poll cycle: `ProviderBPoller.pollAll`

```
for each link in catalog.linksFor(PROVIDER_B):
    poll(link, SCORE,      () -> client.fetchScore(id).toMatchUpdate())
    poll(link, COMMENTARY, () -> client.fetchCommentary(id).toMatchUpdate())

poll(link, resource, fetch):
    try:
        result = ingestion.ingestPoll(fetch())
        health.recordSuccess(...)                 // logs "recovered after N" if N > 0
    catch RuntimeException:
        failures = health.recordFailure(...)      // warn on the first failure of a streak, debug after
```

The `catch` is deliberately broad: whatever goes wrong with one resource of one match must not stop the other resource, other matches or the next cycle.

## 5. Transactions and locking

| Setting (`DatabaseConfig`) | Effect |
|---|---|
| `journal_mode = WAL` | Readers read the last committed state while a write is in progress. |
| `synchronous = FULL` | `COMMIT` returns after the data is flushed to disk. |
| `transaction_mode = IMMEDIATE` | A transaction takes SQLite's single write lock at `BEGIN`, not at its first write. Two writers queue at `BEGIN`; neither can fail half way through. |
| `busy_timeout = 5000` | A writer waits up to 5 seconds for the lock. After that the request fails with `500` and the provider retries. |

- **Writes** run inside `TransactionTemplate.execute` in `IngestionService`: one transaction per webhook delivery, one per polled score, one per polled commentary list.
- **Reads** run in auto-commit mode, one statement each, so they never take the write lock.
- The connection pool (HikariCP) has 8 connections. More than one connection matters for reads only; SQLite admits one writer at a time regardless.

## 6. API contracts

### 6.1 Client read API

| Endpoint | `200` body |
|---|---|
| `GET /matches` | `{ matches: [ { id, title, status, score } ] }` |
| `GET /matches/{id}` | `{ id, title, status, score, source, updatedAt }` |
| `GET /matches/{id}/score` | `{ matchId, status, innings, runs, wickets, overs, source, sequence, revision, providerTime, updatedAt }` |
| `GET /matches/{id}/commentary` | `{ matchId, source, items: [ { ballId, sequence, revision, innings, over, ball, text, providerTime, updatedAt } ] }` |
| `GET /matches/{id}/providers` | `{ matchId, providers: [ { provider, providerMatchId, precedence, servesScore, servesCommentary, snapshot, commentaryCount, poll } ] }` |

- `score` is `{ innings, runs, wickets, overs }` or `null`.
- `status` is one of `scheduled`, `live`, `innings_break`, `completed`, `abandoned`.
- `source` is `provider-a`, `provider-b` or `null`.
- Timestamps are ISO-8601 strings in UTC.
- In `/providers`, `poll` is `null` for the push provider and `{ score, commentary }` for the polled one, each `{ lastAttemptAt, lastSuccessAt, consecutiveFailures, lastError }` or `null` before the first attempt.

### 6.2 Webhook

`POST /webhooks/provider-a`, `Content-Type: application/json`.

| Field | Rule |
|---|---|
| `provider` | required, must be `provider-a` |
| `deliveryId` | required, not blank |
| `occurredAt` | optional; an ISO-8601 instant when present |
| `providerMatchId` | required; must be mapped in the catalog, otherwise `422` |
| `snapshot` | optional object |
| `snapshot.sequence` | required integer |
| `snapshot.revision` | required integer, at least 1 |
| `snapshot.status` | required, one of the five statuses |
| `snapshot.innings` | required integer, at least 1 |
| `snapshot.runs`, `snapshot.wickets` | required integers, at least 0 |
| `snapshot.overs` | required string, not interpreted |
| `commentary` | optional object |
| `commentary.ballId` | required, not blank |
| `commentary.sequence` | required integer |
| `commentary.revision` | required integer, at least 1 |
| `commentary.innings` | required integer, at least 1 |
| `commentary.over`, `commentary.ball` | required integers, not range-checked |
| `commentary.text` | required string, stored as given |
| whole event | at least one of `snapshot` and `commentary` |

Unknown fields are ignored. A non-integer number such as `4.7` where an integer is required is rejected.

`200` body: `{ deliveryId, result, matchId, snapshot, commentary }` with `result` in `processed`, `duplicate` and `snapshot`/`commentary` in `applied`, `ignored`, `absent`. The last two fields are omitted for a duplicate.

### 6.3 Errors

Every error is `application/problem+json` (RFC 9457): `{ title, status, detail, instance }`, plus `errors: [ { field, message } ]` for field validation.

| Status | When | Raised by |
|---|---|---|
| `400` | unreadable body, wrong type, invalid or missing field, empty event | Spring's body reading and Bean Validation; `InvalidEventException` |
| `404` | unknown client match id; unknown path | `MatchNotFoundException` |
| `405`, `415` | wrong method or content type | Spring MVC |
| `422` | unmapped `providerMatchId` | `UnknownProviderMatchException` |
| `500` | anything unexpected, for example the database lock timed out | fallback handler; nothing was committed |

## 7. Configuration

Bound by `AggregatorProperties` from `application.yml`; any value can be overridden with `--name=value`. A missing or invalid value stops startup.

```yaml
aggregator:
  database:
    path: ./data/aggregator.db      # parent directories are created
    pool-size: 8
  provider-b:
    base-url: http://localhost:8081
    connect-timeout: 1s
    request-timeout: 2s
    poll:
      enabled: true
      interval: 1s
  matches:
    - id: match-1001                # the id clients see
      title: "Falcons vs Titans - Super Over"
      providers:                    # order is precedence; the first is the primary
        - name: provider-a
          provider-match-id: a-match-1001
        - name: provider-b
          provider-match-id: b-match-1001
```

`MatchCatalog` rejects: a match id configured twice, a provider listed twice for one match, and one provider match id mapped to two matches.

## 8. Mock providers

### 8.1 mock-provider-a

Package `com.livematch.mock.providera`.

| Class | Responsibility |
|---|---|
| `scenario/Scenario`, `PushEvent` | The scenario file format: `steps[]` of `{ note, event }`, in arrival order. |
| `scenario/ScenarioLoader` | Reads `scenarios/<name>.json` from the classpath and validates it. |
| `WebhookSender` | Delivers one event at least once. Serialises the body once, so every attempt sends the same bytes. Retries `5xx`, `408`, `429` and I/O errors; returns `REJECTED` on other `4xx`; returns `GAVE_UP` after `max-attempts`. |
| `ScenarioRunner` | Plays the steps in order, prints each answer, sets the exit code. |

To add a scenario, add a JSON file next to the existing ones and run with `--mock-provider-a.scenario=<file name without .json>`.

### 8.2 mock-provider-b

Package `com.livematch.mock.providerb`.

| Class | Responsibility |
|---|---|
| `scenario/Scenario` | The scenario file format: `frames[]`, each of type `publish`, `hold`, `stale` or `error`. |
| `timeline/Timeline` | `Timeline.from(scenario)` plays the scenario once at startup and stores, for every frame, the exact reply of each endpoint. |
| `timeline/FrameCursor` | The index of the current frame. `advance()` stops at the last frame; `goTo(n)` jumps. |
| `web/ProviderController` | The two provider endpoints. They look up the current frame and never change state. |
| `web/ControlController` | `GET /control/state`, `POST /control/advance`, `POST /control/frame/{index}`. |
| `AutoAdvancer` | In `auto` mode, calls `advance()` every `step-interval`. |

How each frame type is turned into replies:

| Type | Score reply | Commentary reply | Provider state |
|---|---|---|---|
| `publish` | the new current snapshot, `asOf` = this frame's time | all balls so far, in sequence order | moves forward |
| `hold` | the last good reply, byte for byte | the last good reply | unchanged |
| `stale` | the snapshot from `framesBack` frames ago with `asOf` = **this** frame's time | the list from that older frame | unchanged |
| `error` | the given status, `503` by default | the same status | unchanged |

`Timeline.from` rejects a scenario that contradicts itself: a first frame without a snapshot, a published snapshot that is not newer, a republished ball without a higher revision, a `stale` frame that does not point at an older snapshot.

Frame time is `startsAt + index * secondsPerFrame` from the scenario file, not the wall clock, so every response is identical on every run.

## 9. Test design

| Level | Classes | What it proves |
|---|---|---|
| SQL | `ScoreSnapshotRepositoryTest`, `CommentaryRepositoryTest`, `PushDeliveryLedgerTest`, `DatabaseConfigTest` | each rule in isolation, on a real SQLite file |
| Whole service over HTTP | `PushIngestionTest`, `WorkedExampleTest`, `PollIngestionTest`, `PrecedenceTest`, `ReadApiTest`, `WebhookContractTest`, `ConcurrencyTest`, `ProviderAScenarioReplayTest` | behaviour as a provider or client sees it |
| Whole service, started twice | `RestartTest`, `ConfiguredPrimaryTest` | persistence across a restart; precedence as configuration |
| Plain unit | `MatchCatalogTest`, `ProviderBClientTest` | configuration validation; an unreachable provider |
| Mocks | `ScenarioFilesTest`, `WebhookSenderTest`, `ScenarioRunnerTest`, `TimelineTest`, `ProviderEndpointsTest` | each mock produces what the assignment requires |

Test support (`aggregator/src/test/java/com/livematch/aggregator/support/`):

| Class | Role |
|---|---|
| `IntegrationTestBase` | Starts the real application once for all subclasses, on a random port, with a SQLite file under `target/test-db`. Empties the tables before each test. The background poller is off; tests call `poller.pollAll()`. |
| `StubProviderB` | A real HTTP server whose two replies a test sets explicitly: a score, a list, a status, a delay. |
| `RunningAggregator` | Starts a separate, complete application on a chosen database file. Starting a second one on the same file is the restart. |
| `PushEvent`, `ApiClient`, `ApiResponse` | Build webhook bodies; send HTTP; read JSON with JsonPath. |

No test uses a mocking library, and no test waits on a timer for something to happen in the background.

## 10. How to change things

| Change | Where |
|---|---|
| **Make Provider B the primary** | Swap the two entries under `aggregator.matches[0].providers` in `application.yml` and restart. No code. `ConfiguredPrimaryTest` does this with command-line arguments. |
| **Change the poll interval or timeouts** | `aggregator.provider-b.poll.interval`, `connect-timeout`, `request-timeout`. |
| **Add a match** | Add an entry under `aggregator.matches`. The poller picks up every match that has a `provider-b` link. |
| **Add a third provider** | Add a constant to `Provider`. Write an adapter that builds a `MatchUpdate` and calls `ingestPush` (if the provider has a delivery id) or `ingestPoll`. List it under the match in `application.yml`. Storage and the read side need no change, because every table and query is already keyed by provider. |
| **Change the precedence rule** | `MatchQueryService.fromFirstProviderWithData` is the only place that chooses a provider. |
| **Add automatic failover** | In the same method, skip a provider that is not fresh. Freshness needs a per-provider "last successful update" time: `PollHealthRegistry` has it for the polled provider; for the push provider, record the time of the last accepted delivery. Add a minimum hold time so the view does not flap. |
| **Paginate commentary** | Add `AND sequence > :after ... LIMIT :limit` to `CommentaryRepository.FIND_IN_DISPLAY_ORDER` and request parameters to `MatchController.commentary`. The existing index already serves it. |
| **Add an `ETag`** | In `MatchController.score`, build it from `source`, `sequence` and `revision` and answer `304` when it matches `If-None-Match`. |
| **Keep the history of corrections** | In `IngestionService.apply`, when a write returns `true`, also insert the new version into an append-only history table, inside the same transaction. |
| **Change what a correction replaces** | The `DO UPDATE SET` list in `CommentaryRepository.APPLY_IF_NEWER_REVISION`. |
| **Accept an event with neither part** | Remove the check in `ProviderAEvent.toMatchUpdate`. |
| **Move to PostgreSQL** | Replace `DatabaseConfig` and the driver dependency. The three rule statements run unchanged. Under PostgreSQL's default isolation each of them is still atomic, because a conflicting row is locked before its `WHERE` is evaluated. |
| **Clean up the delivery ledger** | A scheduled `DELETE FROM push_deliveries WHERE received_at < :cutoff`, with the cutoff longer than the provider's retry window. |
| **Add a Provider B frame** | Add an object to `frames` in `mock-provider-b/src/main/resources/scenarios/full-match.json`. `Timeline.from` validates it at startup. |

## 11. Conventions used in the code

- Java 17. Records for all data; no Lombok.
- Constructor injection only; no field injection in production code.
- `@Nullable` (JSpecify) marks every value that may be null; everything else is non-null.
- SQL is a named constant next to the method that runs it.
- A comment says why, not what. Each class has a short header stating its responsibility.
