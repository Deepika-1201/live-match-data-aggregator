# Product Requirements: Live Match Data Aggregator

| | |
|---|---|
| Status | Implemented (v1.0.0) |
| Source | FanCode backend assignment "Live Sports Match Data Aggregator" |
| Related | [DESIGN.md](../DESIGN.md) for decisions, [ARCHITECTURE.md](ARCHITECTURE.md) for the high-level design, [LLD.md](LLD.md) for the low-level design |

This document states **what** the system must do and how we know it does it. It does not explain how it is built; the other three documents do.

## 1. Problem

A sports app shows live scores, match status and ball-by-ball commentary. That data comes from third-party providers, and providers are unreliable in specific, predictable ways:

- they **retry** a message they already delivered,
- they **delay** a message so it arrives after newer ones,
- they **repeat** content they already sent,
- they **reorder** messages,
- they **correct** a fact they sent earlier,
- they **fail** for a while.

If the backend takes each message at face value, users see the score go backwards, the same ball twice, or commentary in the wrong order. The product need is a backend that turns two such provider feeds into one stable, correct view of a match.

## 2. Goals and non-goals

**Goals**

1. Ingest one live cricket match from two providers: one that pushes webhooks (Provider A) and one that must be polled (Provider B).
2. Never let a duplicate, late, stale or repeated message corrupt stored state.
3. Serve one score and one commentary list per match through a read API.
4. Keep serving the last good data when a provider fails, and keep everything across a restart.
5. Be runnable by a reviewer on one machine from the README, with no accounts, credentials or infrastructure to set up.

**Non-goals** (explicitly excluded by the assignment)

- A cricket scoring engine. Runs, wickets and overs are never computed from commentary.
- Authentication, user accounts, a frontend, cloud deployment.
- Surviving a wiped database, or running more than one instance.
- Automatic failover between providers (described in DESIGN.md, not built).

## 3. Who uses it

| Actor | What they need |
|---|---|
| **Client app** (mobile or web) | Current status, score and commentary for a match, always available, never going backwards. |
| **Provider A** (push) | An endpoint to deliver events to, and a clear rule for when to retry. |
| **Provider B** (polled) | Nothing from us; we call it. It must tolerate being polled on an interval. |
| **Operator / reviewer** | To start everything locally, replay known scenarios, and see why a given score is being served. |

## 4. Glossary

| Term | Meaning |
|---|---|
| **Snapshot** | A provider's complete current scoreboard: status, innings, runs, wickets, overs. A full state, not a delta. |
| **Snapshot version** | The pair `(sequence, revision)`. `sequence` is the provider's publication order; `revision` is a correction counter for that sequence, starting at 1. |
| **Strictly newer** | `(s2, r2)` is strictly newer than `(s1, r1)` when `s2 > s1`, or `s2 = s1` and `r2 > r1`. |
| **Commentary item** | One logical ball: `ballId`, display `sequence`, `revision`, descriptive `innings`/`over`/`ball`, and `text`. |
| **Correction** | A later message for the same `ballId` (or the same snapshot `sequence`) with a higher `revision`. |
| **Delivery** | One webhook message from Provider A, identified by `deliveryId`. A retry reuses the same `deliveryId`. |
| **Client match id** | The match id clients see (`match-1001`). Each provider has its own id for the same match (`a-match-1001`, `b-match-1001`). |
| **Primary provider** | The provider whose data wins when two providers both have data for a match. |

## 5. Functional requirements

Each requirement has an id used in the traceability table in section 9.

### 5.1 Ingestion rules (both providers)

| Id | Requirement |
|---|---|
| **FR-1** | A snapshot is applied only when its `(sequence, revision)` is strictly newer than the snapshot stored for the **same provider** and match. This holds for a delayed message, a retried message and a poll response alike. |
| **FR-2** | A commentary item with a `revision` greater than the stored one for that `ballId` replaces the stored item. An equal or lower revision leaves it as it is. |
| **FR-3** | There is exactly one stored commentary entry per logical ball per provider. Receiving a ball again never creates a second copy. |
| **FR-4** | A newer score is served immediately. A late ball is stored when it arrives and appears in its sequence position. The score is never held back for a missing ball. |
| **FR-5** | Provider timestamps (`occurredAt`, `asOf`) never decide which snapshot or revision wins. |
| **FR-6** | `overs` is stored and returned unchanged. `over` and `ball` are stored and never validated against `overs`. Commentary `text` is stored as given. |
| **FR-7** | Sequence numbers of different providers are never compared with each other. |

### 5.2 Provider A: push

| Id | Requirement |
|---|---|
| **FR-8** | The service exposes a webhook that accepts Provider A's event format, in which `snapshot` or `commentary` may be absent. |
| **FR-9** | Processing the same `(provider, deliveryId)` again leaves stored state unchanged. |
| **FR-10** | The meaning of each webhook response is documented, including what the provider should do if the service crashes around the acknowledgement. |

### 5.3 Provider B: poll

| Id | Requirement |
|---|---|
| **FR-11** | The service polls `GET /provider/matches/:id/score` and `GET /provider/matches/:id/commentary` on an interval and applies FR-1 to FR-7 to the responses. |
| **FR-12** | Polling an unchanged body changes nothing. |
| **FR-13** | A stale response (an older tuple, possibly with a newer timestamp) loses to the stored snapshot. |
| **FR-14** | A provider error leaves the last good stored match available to clients. |

### 5.4 Client read API

| Id | Requirement |
|---|---|
| **FR-15** | `GET /matches` lists known matches with client id, status and a summary score once one exists. |
| **FR-16** | `GET /matches/:id` returns one match with current status and score. |
| **FR-17** | `GET /matches/:id/score` returns current status, innings, runs, wickets and overs. |
| **FR-18** | `GET /matches/:id/commentary` returns one entry per logical ball, in sequence order, using the newest applied revision and its text. It may be empty. |
| **FR-19** | An unknown match id is a client error. |

### 5.5 One view from two providers

| Id | Requirement |
|---|---|
| **FR-20** | What both providers send is persisted in a common internal model. |
| **FR-21** | The mapping from each provider match id to the client match id is recorded. |
| **FR-22** | The read API returns one score and one commentary list, chosen by a deterministic, documented precedence rule. |

### 5.6 Robustness

| Id | Requirement |
|---|---|
| **FR-23** | If two updates for the same match are processed concurrently, the stored result still satisfies FR-1, FR-2, FR-3 and FR-9. |
| **FR-24** | Restarting the process against the same database leaves the stored score, status and commentary available through the read API. |

### 5.7 Mock providers

| Id | Requirement |
|---|---|
| **FR-25** | A push generator POSTs events to a configurable webhook URL and deterministically produces: ordered delivery, a repeated `deliveryId`, out-of-order delivery (a higher commentary sequence before a lower one), delayed delivery of an older snapshot, and a correction of an earlier ball. |
| **FR-26** | A polling mock serves the two provider endpoints over an evolving match and deterministically supports: an unchanged response, a newer score, a new commentary item, a stale response, and a temporary error. |
| **FR-27** | No graded scenario depends on randomness. |

## 6. The worked example (acceptance scenario)

The assignment gives this sequence for Provider A. It is the primary acceptance test: after each arrival, the read API must show exactly the stated score and commentary.

| Step | Arrival | Score afterwards | Commentary afterwards |
|---|---|---|---|
| 1 | `d1`, snapshot `(1, 1)` = 4/0 in `0.4`, ball `b1` rev 1 "four" | 4/0 | b1 |
| 2 | `d2`, snapshot `(2, 1)` = 4/1 in `0.5`, ball `b2` rev 1 "out" | 4/1 | b1, b2 |
| 3 | `d2` again | 4/1 | unchanged |
| 4 | `d4`, snapshot `(4, 1)` = 10/1 in `1.1`, ball `b4` | 10/1 | b1, b2, b4 |
| 5 | `d3`, snapshot `(3, 1)` = 8/1 in `1.0`, ball `b3` | 10/1 | b1, b2, b3, b4 |
| 6 | `d5`, snapshot `(4, 1)` repeated, ball `b2` rev 2 "out, review stays out" | 10/1 | one b2, text replaced |

A genuine score correction, such as `(4, 2)`, must be applied.

## 7. Non-functional requirements

| Id | Requirement | How it is met |
|---|---|---|
| **NFR-1** Runnable locally | One machine, no credentials, no external services. | JDK 17+ only. SQLite is a file; the build tool is downloaded by the wrapper. |
| **NFR-2** Durability | An acknowledged webhook delivery survives a crash. | The response is sent after the transaction commits; commits are flushed to disk. |
| **NFR-3** Availability of reads | Reads work during ingestion and during provider outages. | Reads never wait on writers; a failed poll changes nothing. |
| **NFR-4** Determinism | Same inputs, same stored state, in any arrival order. | The rules depend only on versions, never on arrival time or timestamps. |
| **NFR-5** Explainability | A reviewer can see why a value is served. | Responses name their `source` provider and version; a diagnostics endpoint shows every provider's stored state. |
| **NFR-6** Small scope | About 8 to 10 hours of implementation. | One process, one database file, no extra infrastructure. |

## 8. Out of scope, with the reason

| Item | Why it is out |
|---|---|
| Automatic failover to the other provider | Optional in the assignment. It needs a staleness definition and hysteresis to avoid flapping; designed in DESIGN.md. |
| History of corrections | No API needs it. Only the newest applied revision is stored. |
| Multiple instances | Stated as unnecessary. What would change is in DESIGN.md. |
| Authentication of the webhook | Stated as not required. A real integration would verify an HMAC signature. |
| Commentary pagination | One match has a few hundred balls at most. |

## 9. Traceability: requirement to implementation to test

All paths are under `aggregator/src/` unless they start with `mock-`. Test names are methods in the named class.

| Requirement | Implemented in | Proven by |
|---|---|---|
| FR-1 snapshot rule | `store/ScoreSnapshotRepository.applyIfNewer` | `ScoreSnapshotRepositoryTest.appliesOnlyAStrictlyNewerVersion`, `PushIngestionTest.sequenceIsComparedBeforeRevision` |
| FR-2 revision rule | `store/CommentaryRepository.applyIfNewerRevision` | `CommentaryRepositoryTest`, `PushIngestionTest.aCommentaryCorrectionReplacesTheTextAndKeepsOneEntryPerBall` |
| FR-3 one entry per ball | primary key `(match_id, provider, ball_id)` | `PollIngestionTest.repeatedIdenticalPollsChangeNothingAndNeverCreateASecondCopyOfABall` |
| FR-4 late ball, score not delayed | `ingest/IngestionService` applies snapshot and commentary independently | `PushIngestionTest.anOlderSnapshotArrivingLateKeepsTheNewerScoreAndStillStoresItsBall`, `...theNewerScoreIsServedImmediatelyWithoutWaitingForTheMissingBall` |
| FR-5 timestamps decide nothing | timestamps are never part of a `WHERE` clause | `PushIngestionTest.occurredAtDoesNotDecideWhichSnapshotWins`, `PollIngestionTest.aStalePollLosesToTheStoredSnapshotEvenWhenItCarriesAMoreRecentTimestamp` |
| FR-6 opaque fields | stored as text, no parsing | `ReadApiTest.oversIsReturnedExactlyAsTheProviderSentIt`, `WebhookContractTest.overAndBallAreDescriptiveAndNotValidatedAgainstOvers` |
| FR-7 no cross-provider comparison | every table is keyed by provider | `PrecedenceTest.whenTheProvidersDisagreeThePrimaryProvidersScoreIsServed`, `ScoreSnapshotRepositoryTest.eachProviderHasItsOwnRowAndItsOwnSequence` |
| FR-8 webhook | `ingest/push/ProviderAWebhookController` | `PushIngestionTest`, `WebhookContractTest` |
| FR-9 duplicate delivery | `store/PushDeliveryLedger` inside the ingest transaction | `PushIngestionTest.aRepeatedDeliveryIdLeavesStoredStateUnchanged`, `...IsSkippedEvenWhenItsBodyIsDifferent` |
| FR-10 response contract | README "Webhook contract", DESIGN.md section 7 | `WebhookContractTest` |
| FR-11 polling | `ingest/poll/ProviderBPoller`, `ProviderBClient`, `PollScheduler` | `PollIngestionTest.aPollStoresTheScoreAndTheFullCommentaryList` |
| FR-12 unchanged poll | the same conditional writes | `PollIngestionTest.repeatedIdenticalPolls...` |
| FR-13 stale poll | the same conditional writes | `PollIngestionTest.aStalePoll...`, `...aStaleCommentaryListNeitherRollsBackACorrectionNorRemovesABall` |
| FR-14 provider error | `ProviderBPoller.poll` catches and records, writes nothing | `PollIngestionTest.aProviderErrorLeavesTheLastGoodStateAvailableToClients`, `...anUnusableScoreResponseIsTreatedAsAProviderError` |
| FR-15 to FR-18 read API | `api/MatchController`, `query/MatchQueryService` | `ReadApiTest` |
| FR-19 unknown match | `query/MatchNotFoundException` to `404` | `ReadApiTest.anUnknownMatchIdIsAClientError` |
| FR-20 common model | `domain/MatchUpdate`, both adapters convert into it | `PrecedenceTest.whatBothProvidersSentIsStoredEvenThoughOnlyOneIsServed` |
| FR-21 id mapping | `application.yml` `aggregator.matches`, `catalog/MatchCatalog` | `MatchCatalogTest` |
| FR-22 precedence | `MatchQueryService.fromFirstProviderWithData` | `PrecedenceTest`, `ConfiguredPrimaryTest` |
| FR-23 concurrency | atomic conditional SQL, one transaction per update | `ConcurrencyTest` |
| FR-24 restart | SQLite file | `RestartTest` (two tests) |
| FR-25 push generator | `mock-provider-a`, scenarios `worked-example` and `full-match` | `ScenarioFilesTest`, `ScenarioRunnerTest`, `WebhookSenderTest` |
| FR-26 polling mock | `mock-provider-b`, scenario `full-match` | `ProviderEndpointsTest`, `TimelineTest` |
| FR-27 determinism | scripted JSON timelines, scenario clock instead of wall clock | `ScenarioRunnerTest.twoRunsOfTheSameScenarioSendExactlyTheSameRequests`, `TimelineTest.theSameScenarioAlwaysProducesTheSameFrames` |
| Worked example (section 6) | all of the above | `WorkedExampleTest`, `ProviderAScenarioReplayTest.theWorkedExampleScenarioEndsInTheStateTheAssignmentStates` |

## 10. Assumptions

These are decisions the assignment leaves open. Each is implemented as stated and covered by a test.

1. **Status before any data.** A known match with no snapshot is reported as `scheduled` with a null score and a null `source`.
2. **A correction replaces the whole item.** A higher revision replaces `text` and also `sequence`, `innings`, `over` and `ball`, because the newest revision is the provider's current statement of that ball.
3. **An event must carry something.** A webhook event with neither `snapshot` nor `commentary` is rejected with `400` instead of acknowledged, so a provider bug such as a misspelled field cannot silently lose data.
4. **Unknown fields are ignored; unknown values are not.** Extra JSON fields are tolerated. A `status` outside the five known values is rejected.
5. **The provider is the authority.** A strictly newer snapshot is applied even if it looks odd, for example a status going from `completed` back to `live`.
6. **Among equals, the first arrival is kept.** A repeated `deliveryId` with a different body is still a duplicate. A snapshot with the stored `(sequence, revision)` but different content, or a ball with the stored revision but different text, is not newer and is ignored.
7. **A bad poll response is rejected as a whole.** If any item of a commentary response is invalid, nothing from that response is stored.
