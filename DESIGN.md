# Design

One aggregator process, one SQLite file, two mock providers as separate processes. This document covers the choices the assignment asks about and the limits of what was built. Diagrams and class-level detail are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/LLD.md](docs/LLD.md).

## 1. Database choice

**SQLite**, one file, accessed with plain SQL (Spring `JdbcClient`), no ORM.

- Nothing to install, yet real transactions and durability. The workload is one match with a ball about every 30 seconds.
- Four settings are fixed in code (`DatabaseConfig`) because the design relies on them: **WAL** so readers are never blocked by the writer; **`synchronous=FULL`** so a commit is on disk before the webhook acknowledges; **IMMEDIATE** transactions and a **5 s busy timeout** so concurrent writers queue for the write lock instead of failing.
- No ORM, because both core rules are conditional writes. As SQL, the statement *is* the rule.
- The statements are also valid PostgreSQL, which is the migration path.

## 2. Data model

Three tables, **all keyed by provider**, so one provider's rows are only ever compared with its own.

| Table | Primary key | Holds |
|---|---|---|
| `score_snapshots` | `(match_id, provider)` | the latest applied snapshot: `sequence`, `revision`, status, innings, runs, wickets, `overs`, timestamps |
| `commentary_items` | `(match_id, provider, ball_id)` | the newest applied revision of each ball; indexed by `(match_id, provider, sequence, ball_id)` for display order |
| `push_deliveries` | `(provider, delivery_id)` | every processed webhook delivery: the idempotency ledger |

- **Latest state only.** No API reads history, so none is kept.
- **The match catalog is configuration.** `application.yml` maps `a-match-1001` and `b-match-1001` to the client id `match-1001` and lists the providers in precedence order. The database holds what providers said; configuration holds whom we trust.
- Both paths convert their payload into one internal model, `MatchUpdate { provider, providerMatchId, snapshot?, commentary[] }`. `overs` is opaque text. Provider timestamps are stored for display and never used in a comparison.

## 3. Concurrency

Each rule is **one atomic conditional statement**, a compare-and-set inside the database:

```sql
INSERT INTO score_snapshots (...) VALUES (...)
ON CONFLICT (match_id, provider) DO UPDATE SET ...
WHERE (excluded.sequence, excluded.revision) > (score_snapshots.sequence, score_snapshots.revision)
```

Commentary uses the same shape with `WHERE excluded.revision > commentary_items.revision`; the ledger uses `ON CONFLICT DO NOTHING`. The application never reads a version and then decides to write, so two racing updates cannot both see the old version and overwrite each other. One update is one transaction, SQLite admits one writer at a time, and readers see the last committed state. `ConcurrencyTest` sends 126 requests from 16 threads while a poller runs.

**Single-process assumption.** The rules do not depend on a single process or an in-memory lock; the database enforces them. What does assume one process: the SQLite file is local to one machine, each extra instance would run its own poller (wasteful, still correct), and poll health is kept in memory.

## 4. Idempotency

- **Push.** The first statement of the transaction inserts `(provider, deliveryId)` into the ledger. If the row exists, nothing else runs and the answer is `200 {"result":"duplicate"}`. The ledger row and the delivery's effects commit together. Identity is the `deliveryId`, not the body.
- **Poll.** A poll response has no identity and needs none: the version rules make any repeat a no-op that writes zero rows.
- **Rejected events** (`4xx`) store nothing and do not use up their `deliveryId`.

## 5. Push path and poll path

Both end in the same `IngestionService`, so the rules exist once. They differ only at the edges:

| | Push (Provider A) | Poll (Provider B) |
|---|---|---|
| Trigger | the provider's HTTP request | our scheduler, fixed delay of 1 s, cycles never overlap |
| Unit of work | one event: at most one snapshot and one ball | score: one snapshot; commentary: the full list |
| Duplicate protection | delivery ledger, then the version rules | the version rules alone |
| Transaction | ledger, snapshot and ball together | score and commentary separately; one can fail without the other |
| Who retries | the provider, with the same `deliveryId` | we do, on the next cycle |
| A missed message | is lost unless retried, so we acknowledge only after commit | heals itself: the next good poll carries the full state |
| Invalid input | `400` or `422`, nothing stored | a provider error; the whole response is dropped |

## 6. Provider precedence and conflict handling

**Rule.** Each match lists its providers in a configured order; the first is the primary. For the score, and separately for the commentary, the read API serves the complete view of **the first provider in that order that has stored data**. Views are never merged, sequence numbers of different providers are never compared, and every response names its `source`.

- When providers disagree, the primary wins, whatever the secondary's sequence numbers say.
- The secondary is served only while the primary has no data at all.
- **Primary outage:** its last good data keeps being served; there is no automatic failover. A manual failover is a configuration change (swap the order, restart), immediate because the secondary's state is already stored in the same shape.
- **Automatic failover, not built:** switch when the primary has had no successful update for a threshold while the match is live and the secondary is fresh, with a minimum hold time so the view does not flap. The score may visibly change at the switch, since the two providers' sequences cannot be reconciled.

## 7. Failure recovery

The webhook answers only **after commit**, so each status has one meaning: `200` is durably stored, never retry; `400`, `415` and `422` can never succeed unchanged; `5xx`, a timeout or a dropped connection is unknown, so retry with the same `deliveryId`.

- **Crash before commit:** nothing is stored. The provider's retry is processed normally.
- **Crash after commit, before the response:** the retry finds its `deliveryId` in the ledger and gets `200 duplicate`.
- **Restart:** all state, including the ledger, is in the file. The poller catches up because each poll returns the provider's full state. `RestartTest` also checks that the rules still hold against pre-restart state.
- **Provider B errors** (`5xx`, timeout, unreachable, invalid or mismatched body): nothing is written, reads keep serving the last good state, the next cycle retries. The failure is logged when it starts and when it ends, and is visible in `GET /matches/{id}/providers`.

## 8. Caching

**None, on purpose.** Every read is a primary-key lookup or one index range scan on a local file, and reads do not block on writes. A cache would add an invalidation problem without removing a cost. When reads grow: first an `ETag` built from `(source, sequence, revision)` with a one-second `Cache-Control`, so a CDN absorbs polling clients; then an in-process read model updated at commit; then Redis once there is more than one instance.

## 9. The first bottleneck

**The poll path, before reads.** One scheduler thread polls matches one after another, so a cycle costs two round trips per match and data gets staler in proportion to the number of matches. Each commentary poll also carries the full list: one upsert per ball per second per match, even when nothing changed. The second limit is SQLite's single writer with a disk flush per commit.

## 10. Hundreds of live matches and heavy read traffic

- **Storage:** PostgreSQL with the same statements; row-level locks let writers for different matches run in parallel.
- **Polling:** bounded parallelism with per-provider rate limits; skip unchanged bodies with `If-None-Match` or a body hash; poll live matches often and scheduled or completed ones rarely.
- **More instances:** the webhook is already safe. The poller needs a leader or per-match leases.
- **Ingestion:** append webhook events to a durable log partitioned by match and apply from workers, to absorb bursts. No ordering guarantee is needed: for a provider that sends one content per version, the rules give the same result in any order.
- **Reads:** a cached, versioned served view per match; a CDN with a 1 to 2 second TTL; push to clients over SSE or WebSocket instead of client polling; paginated commentary.
- **Operations:** metrics for ingest lag, ignored and duplicate counts, poll failures and provider freshness; ledger retention; versioned migrations; an HMAC signature on the webhook.

## Assumptions and limits

1. A known match with no snapshot is reported as `scheduled` with a null score and a null `source`.
2. A higher commentary revision replaces the whole item, not only its text.
3. A webhook event with neither `snapshot` nor `commentary` is rejected with `400`, so a provider bug cannot silently lose data.
4. Unknown JSON fields are ignored; an unknown `status` is rejected.
5. A strictly newer snapshot is applied as is. State transitions are not policed; the provider is the authority.
6. If a provider sends two different contents under one version or one `deliveryId`, the first to arrive is kept.
7. A commentary poll with any invalid item is dropped as a whole.
8. `GET /matches/{id}/providers` is an extra endpoint. It shows each provider's stored state, which one is served, and recent poll outcomes, so the precedence rule and the last-good behaviour can be seen from outside. Mock Provider B has `/control/*` endpoints for stepping through its timeline by hand.
9. Not built: authentication, automatic failover, correction history, pagination, ledger clean-up, more than one instance.
