# Live Match Data Aggregator

[![CI](https://github.com/Deepika-1201/live-match-data-aggregator/actions/workflows/ci.yml/badge.svg)](https://github.com/Deepika-1201/live-match-data-aggregator/actions/workflows/ci.yml)

A backend that ingests one live cricket match from two providers and serves one set of read APIs.

- **Provider A pushes** webhook events. They can be retried, duplicated, reordered, delayed and corrected.
- **Provider B is polled.** Its responses can be unchanged, stale, or errors.
- The **aggregator** stores what both send in SQLite and serves one score and one commentary list per match. A duplicate, late or stale message never moves the score backwards and never creates a second copy of a ball.

Everything runs on one machine, either in Docker containers or as three plain Java processes, with one SQLite file. There are no accounts, credentials or external services.

| Document | What it is for |
|---|---|
| this README | setup with or without Docker, how to verify it, key design decisions, assumptions, API reference |
| [DESIGN.md](DESIGN.md) | the design decisions the assignment asks for, in about three pages |
| [docs/PRD.md](docs/PRD.md) | requirements, acceptance scenario, requirement-to-test traceability |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | high-level design with diagrams |
| [docs/LLD.md](docs/LLD.md) | low-level design: classes, schema, SQL, how to change things |

## What is in the repository

| Module | What it is | Port |
|---|---|---|
| `aggregator` | The aggregation service: webhook, poller, SQLite storage, client read API | 8080 |
| `mock-provider-a` | Mock **push** provider: plays a scripted list of webhook deliveries, then exits | none |
| `mock-provider-b` | Mock **poll** provider: two HTTP endpoints over a scripted, evolving match | 8081 |

Stack: Java 17, Spring Boot 4.1, SQLite, Maven. The mocks share no code with the aggregator; the JSON contract is the only thing they have in common.

## Quick start with Docker

The only requirement is Docker with the Compose plugin (Docker Desktop includes it). No JDK or Maven is needed on the host.

```bash
# Build the three images, then start the aggregator (port 8080) and mock Provider B (port 8081).
docker compose up --build -d

# Push the default match through the webhook. Prints every delivery and its answer, then exits.
docker compose run --rm mock-provider-a

# Read the match.
curl -s http://localhost:8080/matches/match-1001/score
curl -s http://localhost:8080/matches/match-1001/commentary
curl -s http://localhost:8080/matches/match-1001/providers
```

| To do this | Run |
|---|---|
| Run all automated tests on JDK 17 in a container | `docker compose run --rm tests` |
| Replay the assignment's worked example (on a fresh database) | `docker compose down -v && docker compose up -d aggregator`, then `docker compose run --rm mock-provider-a --mock-provider-a.scenario=worked-example` |
| Follow the aggregator's log | `docker compose logs -f aggregator` |
| Restart the aggregator against the same database | `docker compose kill aggregator && docker compose up -d aggregator` |
| Stop everything and keep the database | `docker compose down` |
| Stop everything and delete the database | `docker compose down -v` |

The SQLite file lives in a named volume, so it survives a container restart and `docker compose down`. What each response means, and what to look for, is described under [Exercise the default match](#exercise-the-default-match); the `curl` commands there are the same with Docker.

How the containers are built: one [Dockerfile](Dockerfile) with a build stage and one target per component, and [compose.yaml](compose.yaml), which wires them together. The containers run as an unprivileged user.

These exact commands run in CI: the [workflow](.github/workflows/ci.yml) builds the images, plays the match, checks the read API, kills and restarts the aggregator, and runs the tests in a container.

## Run without Docker

### Requirements

- **JDK 17 or newer** on the `PATH` (`java -version`). The build targets Java 17, and CI runs every test on JDK 17, 21 and 25.
- Internet access for the first build. The Maven wrapper downloads Maven and the dependencies; Maven itself does not need to be installed.

### Build and test

From the repository root:

```bash
./mvnw clean verify          # macOS, Linux, Git Bash
```

```powershell
.\mvnw.cmd clean verify      # Windows PowerShell or cmd
```

This compiles the three modules, runs all 211 tests (well under a minute once the dependencies are downloaded) and builds three runnable jars:

```
aggregator/target/aggregator.jar
mock-provider-a/target/mock-provider-a.jar
mock-provider-b/target/mock-provider-b.jar
```

### Run the three components

Run each command from the repository root, each in its own terminal.

```bash
# Terminal 1: the aggregator on http://localhost:8080, database in ./data/aggregator.db
java -jar aggregator/target/aggregator.jar

# Terminal 2: mock Provider B on http://localhost:8081, the match advances one frame every 2 s
java -jar mock-provider-b/target/mock-provider-b.jar

# Terminal 3: mock Provider A, pushes the default scenario to the aggregator's webhook and exits
java -jar mock-provider-a/target/mock-provider-a.jar
```

The order does not matter. Until Provider B is up, the aggregator logs one warning per endpoint (score and commentary) that the provider is unreachable, and keeps polling.

> **Start each scenario from a fresh database.** Running a scenario a second time against the same database changes nothing, by design: every delivery is recognised as a duplicate and every polled snapshot is not newer than the stored one. To start over, stop the aggregator and delete the `data` directory (with Docker: `docker compose down -v`).

## Exercise the default match

The default match is a one-over-a-side "Super Over", Falcons vs Titans. Clients see it as `match-1001`; Provider A calls it `a-match-1001` and Provider B calls it `b-match-1001`. Both mocks tell the same match with their own sequence numbers and their own wording.

**1. Start the aggregator and mock Provider B** (`docker compose up --build -d`, or terminals 1 and 2 above). Provider B's match starts evolving. While only Provider B has sent data, the read API serves Provider B:

```bash
curl -s http://localhost:8080/matches/match-1001/score
```

```json
{"matchId":"match-1001","status":"live","innings":1,"runs":0,"wickets":0,"overs":"0.1",
 "source":"provider-b","sequence":3,"revision":1,
 "providerTime":"2026-10-22T14:01:00Z","updatedAt":"2026-12-01T18:30:01.441Z"}
```

**2. Run mock Provider A** (`docker compose run --rm mock-provider-a`, or terminal 3). It prints every delivery and what the webhook answered:

```
[ 4/20] ORDERED DELIVERY: ball 0.2 goes for four.
        sent      deliveryId=a-004  snapshot (4,1) live 4/0 in 0.2  ball inn1-0.2 seq 4 rev 1
        answered  HTTP 200  processed  snapshot=applied  commentary=applied
[ 5/20] REPEATED deliveryId: a-004 again, the same body. Stored state must not change.
        sent      deliveryId=a-004  snapshot (4,1) live 4/0 in 0.2  ball inn1-0.2 seq 4 rev 1
        answered  HTTP 200  duplicate
[ 6/20] OUT OF ORDER: a-006 overtakes a-005. Ball 0.4 with commentary sequence 6 arrives before sequence 5.
        sent      deliveryId=a-006  snapshot (6,1) live 5/1 in 0.4  ball inn1-0.4 seq 6 rev 1
        answered  HTTP 200  processed  snapshot=applied  commentary=applied
[ 7/20] DELAYED OLDER SNAPSHOT: a-005 arrives late with (5, 1) = 5/0. The score must stay 5/1; ball 0.3 must appear before ball 0.4.
        sent      deliveryId=a-005  snapshot (5,1) live 5/0 in 0.3  ball inn1-0.3 seq 5 rev 1
        answered  HTTP 200  processed  snapshot=ignored  commentary=applied
...
Done: 20 deliveries, 20 acknowledged, 0 not acknowledged.
```

**3. Read the match.** Provider A is the configured primary, so as soon as it has data the read API serves Provider A:

```bash
curl -s http://localhost:8080/matches
curl -s http://localhost:8080/matches/match-1001
curl -s http://localhost:8080/matches/match-1001/score
curl -s http://localhost:8080/matches/match-1001/commentary
```

```json
{"matchId":"match-1001","status":"completed","innings":2,"runs":12,"wickets":1,"overs":"0.4",
 "source":"provider-a","sequence":15,"revision":1,
 "providerTime":"2026-10-22T14:09:30Z","updatedAt":"2026-12-01T18:30:09.779Z"}
```

The commentary has ten balls in sequence order, `inn1-0.1` to `inn2-0.4`. Ball `inn1-0.3` sits before `inn1-0.4` although it arrived after it, and `inn1-0.6` is at revision 2 with the corrected text.

**4. See both providers side by side.** Provider B keeps evolving for about 40 seconds: an unchanged response, a stale response, two 503 answers, a correction and a late ball. Its state is stored separately and is visible here even though Provider A is the one being served:

```bash
curl -s http://localhost:8080/matches/match-1001/providers
curl -s http://localhost:8081/control/state        # which frame mock Provider B is on
```

A sample response, taken after both mocks had finished:

```json
{"matchId":"match-1001","providers":[
  {"provider":"provider-a","providerMatchId":"a-match-1001","precedence":1,
   "servesScore":true,"servesCommentary":true,
   "snapshot":{"sequence":15,"revision":1,"status":"completed","innings":2,"runs":12,"wickets":1,"overs":"0.4",
               "providerTime":"2026-10-22T14:09:30Z","updatedAt":"2026-12-01T18:30:09.779Z"},
   "commentaryCount":10,"poll":null},
  {"provider":"provider-b","providerMatchId":"b-match-1001","precedence":2,
   "servesScore":false,"servesCommentary":false,
   "snapshot":{"sequence":15,"revision":1,"status":"completed","innings":2,"runs":12,"wickets":1,"overs":"0.4",
               "providerTime":"2026-10-22T14:09:30Z","updatedAt":"2026-12-01T18:30:35.736Z"},
   "commentaryCount":10,
   "poll":{"score":{"lastAttemptAt":"2026-12-01T18:30:40.778Z","lastSuccessAt":"2026-12-01T18:30:40.778Z",
                    "consecutiveFailures":0,"lastError":null},
           "commentary":{"lastAttemptAt":"2026-12-01T18:30:40.781Z","lastSuccessAt":"2026-12-01T18:30:40.781Z",
                         "consecutiveFailures":0,"lastError":null}}}
]}
```

In the aggregator's log, Provider B's outage looks like this for each of the two endpoints, and the read API keeps answering throughout:

```
WARN poll provider-b match=match-1001 SCORE failed: HTTP 503. Serving the last good state.
WARN poll provider-b match=match-1001 COMMENTARY failed: HTTP 503. Serving the last good state.
INFO poll provider-b match=match-1001 SCORE recovered after 4 failed attempt(s)
INFO poll provider-b match=match-1001 COMMENTARY recovered after 4 failed attempt(s)
```

Polls that change nothing, including the stale one, are logged at debug level. To see them, start the aggregator with `--logging.level.com.livematch.aggregator.ingest.poll=debug`.

### Replay the assignment's worked example

On a fresh database (stop the aggregator, delete `data`, start it again; Provider B is not needed):

```bash
java -jar mock-provider-a/target/mock-provider-a.jar --mock-provider-a.scenario=worked-example
```

This sends the six arrivals of the assignment's "Worked push example" table in the same order: `d1`, `d2`, `d2` again, `d4`, `d3`, `d5`. Afterwards:

```bash
curl -s http://localhost:8080/matches/match-1001/score        # 10/1 in 1.1, from snapshot (4, 1)
curl -s http://localhost:8080/matches/match-1001/commentary   # b1, b2, b3, b4; b2 reads "out, review stays out"
```

### Restart against the same database

Stop the aggregator any way you like, including killing the process, and start it again with the same command. The same `curl` calls return the same score, status and commentary, and a delivery that was acknowledged before the restart is still answered with `"result":"duplicate"`.

## Key design decisions

The short version. [DESIGN.md](DESIGN.md) gives the reasoning, the alternatives and the limits.

| Decision | Why |
|---|---|
| **Versions decide, never arrival order or timestamps.** A snapshot is stored only if its `(sequence, revision)` is strictly newer than the stored one for the same provider; a ball only if its `revision` is higher. | Providers deliver late, twice and out of order. With this rule any order of the same messages ends in the same state. |
| **Each rule is one atomic SQL statement** (`INSERT ... ON CONFLICT ... DO UPDATE ... WHERE newer`). | The comparison and the write cannot be separated, so two concurrent updates cannot overwrite each other. |
| **A delivery ledger in the same transaction** as the delivery's effects, and the webhook answers only after commit. | A retried `deliveryId` is skipped, and a crash can never leave a delivery half applied or acknowledged but lost. |
| **One ingestion service for both paths.** The webhook and the poller only translate their provider's format into a common model. | The rules exist once, so push and poll cannot drift apart. |
| **Each provider's view is stored separately; the read API serves the configured primary.** The other provider is served only while the primary has no data. Views are never merged. | Sequence numbers of two providers are not comparable. A configured order is deterministic and easy to explain. There is no automatic failover. |
| **A failed poll writes nothing.** | Clients keep getting the last good state, and the next good poll catches up because it carries the provider's full state. |
| **SQLite, one file**, in WAL mode with every commit flushed to disk. | Real transactions and durability with nothing to install, which is all one match needs. The same SQL runs on PostgreSQL. |
| **No cache.** | Every read is a key lookup on a local file. A cache would add invalidation and save nothing at this size. |
| **Scripted mocks** driven by JSON scenario files. | The graded behaviours are deterministic and readable: the file shows exactly what will be sent. |

## Assumptions

Decisions the assignment leaves open. Each is implemented as stated and covered by a test.

1. A known match with no snapshot yet is reported as `scheduled` with a null score and a null `source`.
2. A higher commentary revision replaces the whole item (text, sequence and the descriptive fields), because the newest revision is the provider's current statement of that ball.
3. A webhook event with neither `snapshot` nor `commentary` is rejected with `400` instead of acknowledged, so a provider bug such as a misspelled field cannot silently lose data.
4. Unknown JSON fields are ignored; a `status` outside the five known values is rejected.
5. A strictly newer snapshot is applied as it is, even if the status appears to go backwards. The provider is the authority.
6. `deliveryId` identifies a delivery. A repeated `deliveryId` with a different body is still a duplicate; likewise a snapshot or ball repeating a stored version with different content is ignored.
7. A poll response with any invalid item is rejected as a whole and treated as a provider error.
8. One aggregator instance, one machine. What would change for more is in DESIGN.md.

## Client API

Base URL `http://localhost:8080`. All responses are JSON.

| Endpoint | Returns |
|---|---|
| `GET /matches` | Every known match: `id`, `title`, `status`, and `score` (null until a snapshot exists) |
| `GET /matches/{id}` | One match: `status`, `score`, the `source` provider and `updatedAt` |
| `GET /matches/{id}/score` | `status`, `innings`, `runs`, `wickets`, `overs`, plus `source`, `sequence`, `revision`, `providerTime`, `updatedAt` |
| `GET /matches/{id}/commentary` | `items`: one entry per ball in sequence order, at its newest applied revision; empty before the first ball |
| `GET /matches/{id}/providers` | Diagnostics: what each provider has stored, which one is served, how the latest polls went |

Things to know when reading a response:

- `source` is the provider whose data is being served. It is `null` when no provider has sent that data yet.
- Before the first snapshot, a known match has `status: "scheduled"`, a null score and a null `source`.
- `overs` is the provider's string, returned unchanged.
- `sequence` and `revision` are the version of the served snapshot within its provider. They are not comparable across providers.
- `providerTime` is the provider's own timestamp (`occurredAt` or `asOf`). `updatedAt` is when the aggregator applied the data. Neither decides which data wins.

```bash
curl -s http://localhost:8080/matches
```

```json
{"matches":[{"id":"match-1001","title":"Falcons vs Titans - Super Over","status":"completed",
             "score":{"innings":2,"runs":12,"wickets":1,"overs":"0.4"}}]}
```

```bash
curl -s http://localhost:8080/matches/match-1001
```

```json
{"id":"match-1001","title":"Falcons vs Titans - Super Over","status":"completed",
 "score":{"innings":2,"runs":12,"wickets":1,"overs":"0.4"},
 "source":"provider-a","updatedAt":"2026-12-01T18:30:09.779Z"}
```

```bash
curl -s http://localhost:8080/matches/match-1001/commentary
```

```json
{"matchId":"match-1001","source":"provider-a","items":[
  {"ballId":"inn1-0.1","sequence":3,"revision":1,"innings":1,"over":0,"ball":1,
   "text":"Left alone outside off stump. Dot ball.",
   "providerTime":"2026-10-22T14:01:00Z","updatedAt":"2026-12-01T18:30:04.860Z"},
  {"ballId":"inn1-0.2","sequence":4,"revision":1,"innings":1,"over":0,"ball":2,
   "text":"Driven on the up through the covers for four.",
   "providerTime":"2026-10-22T14:02:00Z","updatedAt":"2026-12-01T18:30:05.168Z"}
]}
```

**Errors** are RFC 9457 problem documents with content type `application/problem+json`. An unknown match id is a `404`:

```bash
curl -i http://localhost:8080/matches/no-such-match
```

```json
{"title":"Unknown match","status":404,"detail":"No match with id 'no-such-match'","instance":"/matches/no-such-match"}
```

## Webhook contract (Provider A)

`POST http://localhost:8080/webhooks/provider-a` with `Content-Type: application/json`. `snapshot` or `commentary` may be absent, but not both.

```bash
curl -s -X POST http://localhost:8080/webhooks/provider-a \
  -H 'Content-Type: application/json' \
  -d '{
    "provider": "provider-a",
    "deliveryId": "d-1042",
    "occurredAt": "2026-10-22T14:03:11.000Z",
    "providerMatchId": "a-match-1001",
    "snapshot": {"sequence": 42, "revision": 1, "status": "live", "innings": 1, "runs": 98, "wickets": 2, "overs": "12.4"},
    "commentary": {"ballId": "inn1-12.4", "sequence": 42, "revision": 1, "innings": 1, "over": 12, "ball": 4,
                   "text": "Full and straight, driven to long-on for four."}
  }'
```

```json
{"deliveryId":"d-1042","result":"processed","matchId":"match-1001","snapshot":"applied","commentary":"applied"}
```

The response is written only **after** the database transaction has committed. That gives each status one meaning:

| Response | Meaning | What the provider should do |
|---|---|---|
| `200`, `"result":"processed"` | The delivery is durably stored. `snapshot` and `commentary` say what happened to each part: `applied`, `ignored` (valid, but not newer than what is stored) or `absent`. | Nothing. Do not retry. |
| `200`, `"result":"duplicate"` | This `deliveryId` had already been stored. Nothing changed. | Nothing. Do not retry. |
| `400` | The body is not readable JSON, a field is missing or invalid, or the event carries neither `snapshot` nor `commentary`. Nothing was stored. | Do not retry unchanged. Fix the event; the same `deliveryId` can be reused. |
| `415` | The `Content-Type` is not `application/json`. Nothing was stored. | Do not retry unchanged. |
| `422` | `providerMatchId` is not mapped to a match. Nothing was stored. | Do not retry unchanged. |
| `5xx`, timeout, connection dropped | The outcome is unknown. | Retry with the **same `deliveryId`**, with a pause, until a `2xx` arrives. |

**If the process crashes around the acknowledgement**, the provider sees a dropped connection or a timeout and retries with the same `deliveryId`. Either the crash came before the commit, so nothing was stored and the retry is processed normally; or it came after the commit, so the retry finds the `deliveryId` in the ledger and is answered `200 duplicate`. In both cases the delivery takes effect exactly once. The mock generator follows this rule: on a `5xx`, `408`, `429` or connection error it sends the same delivery again, up to five attempts in total, and it never retries any other `4xx` answer.

## Mock providers

### Mock Provider A (push)

Plays a scenario: a JSON list of webhook events in arrival order (`mock-provider-a/src/main/resources/scenarios/`). Out-of-order and delayed delivery are expressed by the order of the list, so nothing depends on timing or randomness. The process exits with `0` when every delivery was acknowledged and `1` otherwise.

| Scenario | Content |
|---|---|
| `full-match` (default) | 20 deliveries from `scheduled` to `completed`: ordered deliveries, two repeated `deliveryId`s, an out-of-order pair, a delayed older snapshot, a commentary correction, a score correction `(8, 2)`, and a final out-of-date message |
| `worked-example` | The six arrivals of the assignment's worked example |

```bash
java -jar mock-provider-a/target/mock-provider-a.jar \
  --mock-provider-a.scenario=worked-example \
  --mock-provider-a.webhook-url=http://localhost:8080/webhooks/provider-a
```

### Mock Provider B (poll)

Serves `GET /provider/matches/b-match-1001/score` and `GET /provider/matches/b-match-1001/commentary` from a scripted timeline of 21 frames (`mock-provider-b/src/main/resources/scenarios/full-match.json`). A frame is one state a poll can observe. A `GET` never changes anything; only the timer or the control endpoints move the match forward. Timestamps come from the scenario's own clock, so the bodies are identical on every run.

| Frame | What it demonstrates |
|---|---|
| 3 | an **unchanged response** |
| 4 | a **newer score** and a **new commentary item** |
| 6 | a **stale response**: snapshot `(4, 1)` again after `(5, 1)` was served, with a more recent `asOf` |
| 8, 9 | a **temporary error**: both endpoints answer `503` |
| 12 | a correction: snapshot `(8, 2)` and commentary revision 2 |
| 17, 18 | commentary 100 is listed while 90 is missing, then 90 appears |

In the default `auto` mode the frame advances every 2 seconds. To step through it by hand:

```bash
java -jar mock-provider-b/target/mock-provider-b.jar --mock-provider-b.mode=manual

curl -s http://localhost:8081/control/state               # current frame
curl -s -X POST http://localhost:8081/control/advance     # next frame
curl -s -X POST http://localhost:8081/control/frame/6     # jump to a frame, here the stale one
curl -s http://localhost:8081/provider/matches/b-match-1001/score
```

## Configuration

Every setting can be given on the command line as `--name=value`, or as an environment variable, which is what `compose.yaml` does: upper case, `.` becomes `_`, and dashes are dropped, so `aggregator.provider-b.base-url` is `AGGREGATOR_PROVIDERB_BASEURL`.

| Component | Setting | Default | Meaning |
|---|---|---|---|
| aggregator | `server.port` | `8080` | HTTP port |
| aggregator | `aggregator.database.path` | `./data/aggregator.db` | SQLite file |
| aggregator | `aggregator.provider-b.base-url` | `http://localhost:8081` | where to poll Provider B |
| aggregator | `aggregator.provider-b.poll.interval` | `1s` | pause between two poll cycles |
| aggregator | `aggregator.provider-b.poll.enabled` | `true` | set to `false` to stop polling |
| aggregator | `aggregator.matches` (in `application.yml`) | one match | client match id, the provider match ids, and the provider order; **the first provider listed is the primary** |
| mock A | `mock-provider-a.webhook-url` | `http://localhost:8080/webhooks/provider-a` | where to POST |
| mock A | `mock-provider-a.scenario` | `full-match` | scenario to play |
| mock A | `mock-provider-a.step-delay` | `300ms` | pause between deliveries |
| mock B | `server.port` | `8081` | HTTP port |
| mock B | `mock-provider-b.mode` | `auto` | `auto` or `manual` |
| mock B | `mock-provider-b.step-interval` | `2s` | how long each frame is served in `auto` mode |

## Tests

```bash
./mvnw clean verify                                    # everything
./mvnw -pl aggregator test -Dtest=WorkedExampleTest    # one test class
```

```bash
docker compose run --rm tests                          # everything, on JDK 17 in a container
```

The aggregator tests start the real application on a random port with a real SQLite file and talk to it over HTTP. Provider B is replaced by a scriptable stub HTTP server and polls are triggered by the test, so no test depends on timing. No mocking library is used.

**Continuous integration.** Every push runs two things on GitHub Actions: the full build and test suite on JDK 17, 21 and 25, and the Docker Compose setup end to end against real containers.

The cases the assignment lists, and where each one is tested (`aggregator/src/test/java/com/livematch/aggregator/`):

| Required case | Test |
|---|---|
| ordered ingestion | `PushIngestionTest.orderedDeliveriesAdvanceTheScoreAndAppendCommentary` |
| duplicate push delivery | `PushIngestionTest.aRepeatedDeliveryIdLeavesStoredStateUnchanged` |
| an older snapshot after a newer one, the late ball still in sequence order | `PushIngestionTest.anOlderSnapshotArrivingLateKeepsTheNewerScoreAndStillStoresItsBall` |
| a commentary correction | `PushIngestionTest.aCommentaryCorrectionReplacesTheTextAndKeepsOneEntryPerBall` |
| repeated identical polls | `PollIngestionTest.repeatedIdenticalPollsChangeNothingAndNeverCreateASecondCopyOfABall` |
| a stale poll | `PollIngestionTest.aStalePollLosesToTheStoredSnapshotEvenWhenItCarriesAMoreRecentTimestamp` |
| a provider error leaving the last good state in place | `PollIngestionTest.aProviderErrorLeavesTheLastGoodStateAvailableToClients` |
| a restart against the same database | `RestartTest` (both tests) |

Beyond the required list:

| Test class | Covers |
|---|---|
| `WorkedExampleTest` | the assignment's worked example, checked after every step |
| `ConcurrencyTest` | 126 webhook requests from 16 threads with retries and corrections, while Provider B is polled concurrently |
| `PrecedenceTest`, `ConfiguredPrimaryTest` | one view from two providers; the primary is configuration |
| `WebhookContractTest` | every `400`, `415` and `422`; a rejected event stores nothing |
| `ReadApiTest` | response shapes, `404` for an unknown match |
| `ProviderAScenarioReplayTest` | the generator's scenario files replayed through the real webhook |
| `ScoreSnapshotRepositoryTest`, `CommentaryRepositoryTest` | the two rules at the SQL level, including the three examples from the assignment |
| `mock-provider-a`, `mock-provider-b` tests | that each mock deterministically produces every behaviour the assignment requires of it |

## Project layout

```
.
├── aggregator/            the aggregation service
│   └── src/main/java/com/livematch/aggregator/
│       ├── domain/        common internal model: Provider, ScoreSnapshot, CommentaryItem, MatchUpdate
│       ├── catalog/       which provider match feeds which client match, and provider precedence
│       ├── ingest/        IngestionService: the one place where provider data becomes stored state
│       │   ├── push/      Provider A webhook
│       │   └── poll/      Provider B client, poller, scheduler
│       ├── store/         SQL: the snapshot rule, the revision rule, the delivery ledger
│       ├── query/         read side: the precedence rule and the response shapes
│       ├── api/           client read API and error responses
│       └── config/        typed configuration, SQLite setup
├── mock-provider-a/       push generator and its scenarios
├── mock-provider-b/       polling mock and its scenario
├── docs/                  PRD, architecture, low-level design
├── Dockerfile             one build stage, one target per component
├── compose.yaml           the three components and a test runner as containers
├── .github/workflows/     CI: tests on JDK 17, 21 and 25, and the Docker setup end to end
├── DESIGN.md
└── README.md
```

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `Port 8080 was already in use` | Another program uses the port. Start with `--server.port=8090` and pass `--mock-provider-a.webhook-url=http://localhost:8090/webhooks/provider-a` to mock Provider A. |
| Every delivery is answered `duplicate` | The scenario was already played against this database. Delete the `data` directory and restart the aggregator. |
| The score does not follow mock Provider B after it was restarted | A restarted mock starts again from frame 0, and those snapshots are older than the stored ones, so they are ignored until the mock passes the stored version. Delete `data` for a clean run. |
| `./mvnw: Permission denied` | Run `sh mvnw clean verify`. |
| With Docker, `port is already allocated` | Port 8080 or 8081 is taken on the host. Change the left-hand number of the `ports` entry in `compose.yaml`, for example `"8090:8080"`. |
| With Docker, the first build is slow | It downloads the base images and the Maven dependencies once. Later builds reuse them. |
| On Windows, `curl` prints an object instead of JSON | In PowerShell `curl` is an alias of another command. Use `curl.exe`, or run the examples in Git Bash. |
