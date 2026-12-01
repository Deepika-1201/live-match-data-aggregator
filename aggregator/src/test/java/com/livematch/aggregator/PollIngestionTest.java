package com.livematch.aggregator;

import static com.livematch.aggregator.support.StubProviderB.ball;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The poll path. Each test scripts the Provider B stub, runs poll cycles by hand and observes
 * the result through the read API. Provider A sends nothing here, so the read API serves
 * Provider B.
 *
 * <p>Covers the assignment's cases: repeated identical polls, a stale poll, and a provider
 * error leaving the last good state in place.
 */
class PollIngestionTest extends IntegrationTestBase {

    /** Position of provider-b in {@code GET /matches/{id}/providers}, which is in precedence order. */
    private static final String PROVIDER_B = "$.providers[1]";

    @Test
    void aPollStoresTheScoreAndTheFullCommentaryList() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4", "2026-10-22T14:03:11.000Z");
        providerB.commentary(
                ball("inn1-12.3", 75, 1, 1, 12, 3, "Defended."),
                ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));

        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        ApiResponse score = getScore();
        assertThat(score.<String>read("$.source")).isEqualTo("provider-b");
        assertThat(score.<String>read("$.status")).isEqualTo("live");
        assertThat(score.<Integer>read("$.sequence")).isEqualTo(15);
        assertThat(score.<String>read("$.providerTime")).isEqualTo("2026-10-22T14:03:11Z");
        assertThat(clientBallIds()).containsExactly("inn1-12.3", "inn1-12.4");
        assertThat(getCommentary().<String>read("$.source")).isEqualTo("provider-b");
    }

    // ---- repeated identical polls ----

    @Test
    void repeatedIdenticalPollsChangeNothingAndNeverCreateASecondCopyOfABall() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentary(
                ball("inn1-12.3", 75, 1, 1, 12, 3, "Defended."),
                ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();
        String scoreAfterFirstPoll = getScore().body();
        String commentaryAfterFirstPoll = getCommentary().body();

        poller.pollAll();
        poller.pollAll();
        poller.pollAll();

        assertThat(providerB.scoreRequests()).isEqualTo(4);
        assertThat(providerB.commentaryRequests()).isEqualTo(4);
        // Byte-identical responses: not even the updatedAt timestamps moved.
        assertThat(getScore().body()).isEqualTo(scoreAfterFirstPoll);
        assertThat(getCommentary().body()).isEqualTo(commentaryAfterFirstPoll);
        assertThat(clientBallIds()).containsExactly("inn1-12.3", "inn1-12.4");
        assertThat(rowCount("commentary_items")).isEqualTo(2);
        assertThat(rowCount("score_snapshots")).isEqualTo(1);
    }

    // ---- a newer score, a new commentary item, a correction ----

    @Test
    void aNewerScoreAndANewCommentaryItemAreApplied() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();

        providerB.score(16, 1, "live", 1, 99, 2, "12.5");
        providerB.commentary(
                ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."),
                ball("inn1-12.5", 77, 1, 1, 12, 5, "Pushed into the covers for one."));
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("99/2 in 12.5");
        assertThat(clientBallIds()).containsExactly("inn1-12.4", "inn1-12.5");
        assertThat(rowCount("commentary_items")).isEqualTo(2);
    }

    @Test
    void aPolledCorrectionReplacesTheTextOfThatBallOnly() {
        providerB.commentary(
                ball("inn1-12.4", 76, 1, 1, 12, 4, "Four."),
                ball("inn1-12.5", 77, 1, 1, 12, 5, "One run."));
        poller.pollAll();

        providerB.commentary(
                ball("inn1-12.4", 76, 2, 1, 12, 4, "Four, confirmed after a boundary check."),
                ball("inn1-12.5", 77, 1, 1, 12, 5, "One run."));
        poller.pollAll();

        assertThat(clientCommentaryTexts()).containsExactly("Four, confirmed after a boundary check.", "One run.");
        List<Integer> revisions = getCommentary().read("$.items[*].revision");
        assertThat(revisions).containsExactly(2, 1);
        assertThat(rowCount("commentary_items")).isEqualTo(2);
    }

    @Test
    void aPolledScoreCorrectionWithAHigherRevisionIsApplied() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        poller.pollAll();

        providerB.score(15, 2, "live", 1, 96, 2, "12.4");
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("96/2 in 12.4");
        assertThat(getScore().<Integer>read("$.revision")).isEqualTo(2);
    }

    @Test
    void aBallThatAppearsLateInThePolledListIsServedInSequenceOrder() {
        providerB.commentary(
                ball("inn1-0.1", 10, 1, 1, 0, 1, "first"),
                ball("inn1-0.3", 30, 1, 1, 0, 3, "third"));
        poller.pollAll();
        assertThat(clientCommentaryTexts()).containsExactly("first", "third");

        // The provider lists the missing ball last. Display order is sequence, not list position.
        providerB.commentary(
                ball("inn1-0.1", 10, 1, 1, 0, 1, "first"),
                ball("inn1-0.3", 30, 1, 1, 0, 3, "third"),
                ball("inn1-0.2", 20, 1, 1, 0, 2, "second"));
        poller.pollAll();

        assertThat(clientCommentaryTexts()).containsExactly("first", "second", "third");
    }

    // ---- a stale poll ----

    @Test
    void aStalePollLosesToTheStoredSnapshotEvenWhenItCarriesAMoreRecentTimestamp() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4", "2026-10-22T14:03:11.000Z");
        poller.pollAll();

        // An older tuple, stamped later than the snapshot we already hold.
        providerB.score(14, 1, "live", 1, 94, 2, "12.3", "2026-10-22T14:09:00.000Z");
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        ApiResponse score = getScore();
        assertThat(score.<Integer>read("$.sequence")).isEqualTo(15);
        assertThat(score.<String>read("$.providerTime")).isEqualTo("2026-10-22T14:03:11Z");
    }

    @Test
    void theSameTupleWithDifferentContentAndANewerTimestampIsNotApplied() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4", "2026-10-22T14:03:11.000Z");
        poller.pollAll();

        providerB.score(15, 1, "live", 1, 111, 5, "15.0", "2026-10-22T14:30:00.000Z");
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
    }

    @Test
    void aStaleCommentaryListNeitherRollsBackACorrectionNorRemovesABall() {
        providerB.commentary(
                ball("inn1-12.4", 76, 2, 1, 12, 4, "Four, confirmed after a boundary check."),
                ball("inn1-12.5", 77, 1, 1, 12, 5, "One run."));
        poller.pollAll();

        // An older view of the list: the first ball before its correction, the second not there yet.
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Four."));
        poller.pollAll();

        assertThat(clientCommentaryTexts()).containsExactly("Four, confirmed after a boundary check.", "One run.");
    }

    // ---- a provider error leaves the last good state in place ----

    @Test
    void aProviderErrorLeavesTheLastGoodStateAvailableToClients() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();
        String lastGoodScore = getScore().body();
        String lastGoodCommentary = getCommentary().body();
        String lastGoodMatchList = api.get("/matches").body();

        providerB.failWith(503);
        poller.pollAll();
        poller.pollAll();

        assertThat(getScore().status()).isEqualTo(200);
        assertThat(getScore().body()).isEqualTo(lastGoodScore);
        assertThat(getCommentary().body()).isEqualTo(lastGoodCommentary);
        assertThat(api.get("/matches").body()).isEqualTo(lastGoodMatchList);

        // The failure is visible to an operator without changing what clients are served.
        ApiResponse providers = getProviders();
        assertThat(providers.<Integer>read(PROVIDER_B + ".poll.score.consecutiveFailures")).isEqualTo(2);
        assertThat(providers.<String>read(PROVIDER_B + ".poll.score.lastError")).isEqualTo("HTTP 503");
        assertThat(providers.<String>read(PROVIDER_B + ".poll.score.lastSuccessAt")).isNotBlank();
        assertThat(providers.<Integer>read(PROVIDER_B + ".poll.commentary.consecutiveFailures")).isEqualTo(2);
        assertThat(providers.<Integer>read(PROVIDER_B + ".snapshot.runs")).isEqualTo(98);
    }

    @Test
    void pollingResumesNormallyOnceTheProviderRecovers() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();
        providerB.failWith(503);
        poller.pollAll();

        providerB.score(17, 1, "live", 1, 104, 2, "13.0");
        providerB.commentary(
                ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."),
                ball("inn1-12.6", 78, 1, 1, 12, 6, "Six over midwicket."));
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("104/2 in 13.0");
        assertThat(clientBallIds()).containsExactly("inn1-12.4", "inn1-12.6");
        ApiResponse providers = getProviders();
        assertThat(providers.<Integer>read(PROVIDER_B + ".poll.score.consecutiveFailures")).isZero();
        assertThat(providers.<Object>read(PROVIDER_B + ".poll.score.lastError")).isNull();
    }

    @Test
    void aProviderErrorBeforeAnyDataLeavesTheMatchReadableAndEmpty() {
        providerB.failWith(503);

        poller.pollAll();

        assertThat(getScore().status()).isEqualTo(200);
        assertThat(getScore().<String>read("$.status")).isEqualTo("scheduled");
        assertThat(clientBallIds()).isEmpty();
        assertThat(getProviders().<Object>read(PROVIDER_B + ".poll.score.lastSuccessAt")).isNull();
    }

    @Test
    void aFailingScoreEndpointDoesNotStopCommentaryFromBeingApplied() {
        providerB.scoreRespondsWith(503, "");
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));

        poller.pollAll();

        assertThat(clientBallIds()).containsExactly("inn1-12.4");
        ApiResponse providers = getProviders();
        assertThat(providers.<Integer>read(PROVIDER_B + ".poll.score.consecutiveFailures")).isEqualTo(1);
        assertThat(providers.<Integer>read(PROVIDER_B + ".poll.commentary.consecutiveFailures")).isZero();
    }

    @Test
    void aFailingCommentaryEndpointDoesNotStopTheScoreFromBeingApplied() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentaryRespondsWith(503, "");

        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        assertThat(clientBallIds()).isEmpty();
    }

    @Test
    void aProviderThatDoesNotAnswerInTimeIsTreatedAsAProviderError() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();
        String lastGoodScore = getScore().body();

        providerB.score(16, 1, "live", 1, 99, 2, "12.5");
        providerB.respondAfter(Duration.ofMillis(1_500)); // the request timeout in tests is 1 s
        poller.pollAll();

        assertThat(getScore().body()).isEqualTo(lastGoodScore);
        assertThat(getProviders().<String>read(PROVIDER_B + ".poll.score.lastError")).contains("no response within");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableScoreResponses")
    void anUnusableScoreResponseIsTreatedAsAProviderError(String description, int status, String body) {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        poller.pollAll();
        String lastGoodScore = getScore().body();

        providerB.scoreRespondsWith(status, body);
        poller.pollAll();

        assertThat(getScore().body()).isEqualTo(lastGoodScore);
        assertThat(getProviders().<Integer>read(PROVIDER_B + ".poll.score.consecutiveFailures")).isEqualTo(1);
    }

    static Stream<Arguments> unusableScoreResponses() {
        String newerSnapshot = "{\"sequence\":16,\"revision\":1,\"status\":\"live\",\"innings\":1,"
                + "\"runs\":150,\"wickets\":3,\"overs\":\"15.0\",\"asOf\":\"2026-10-22T14:10:00.000Z\"}";
        return Stream.of(
                Arguments.of("HTTP 500", 500, "{\"error\":\"boom\"}"),
                Arguments.of("HTTP 404", 404, "{\"error\":\"no such match\"}"),
                Arguments.of("HTTP 429", 429, "{\"error\":\"slow down\"}"),
                Arguments.of("an HTML error page with status 200", 200, "<html><body>Bad Gateway</body></html>"),
                Arguments.of("empty body", 200, ""),
                Arguments.of("JSON null", 200, "null"),
                Arguments.of("truncated JSON", 200, "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\",\"snapshot\":{\"sequence\":16"),
                Arguments.of("providerMatchId missing", 200,
                        "{\"provider\":\"provider-b\",\"snapshot\":" + newerSnapshot + "}"),
                Arguments.of("a different match's data", 200,
                        "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-9999\",\"snapshot\":" + newerSnapshot + "}"),
                Arguments.of("a different provider's data", 200,
                        "{\"provider\":\"provider-x\",\"providerMatchId\":\"b-match-1001\",\"snapshot\":" + newerSnapshot + "}"),
                Arguments.of("revision below 1", 200,
                        scoreBody(newerSnapshot.replace("\"revision\":1", "\"revision\":0"))),
                Arguments.of("unknown status", 200,
                        scoreBody(newerSnapshot.replace("\"status\":\"live\"", "\"status\":\"rain_delay\""))),
                Arguments.of("overs missing", 200,
                        scoreBody(newerSnapshot.replace("\"overs\":\"15.0\",", ""))),
                Arguments.of("sequence is not an integer", 200,
                        scoreBody(newerSnapshot.replace("\"sequence\":16", "\"sequence\":16.5"))),
                Arguments.of("negative runs", 200,
                        scoreBody(newerSnapshot.replace("\"runs\":150", "\"runs\":-1"))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableCommentaryResponses")
    void anUnusableCommentaryResponseIsRejectedAsAWhole(String description, String body) {
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();
        String lastGoodCommentary = getCommentary().body();

        providerB.commentaryRespondsWith(200, body);
        poller.pollAll();

        // Nothing from the bad response is stored, not even its valid items.
        assertThat(getCommentary().body()).isEqualTo(lastGoodCommentary);
        assertThat(rowCount("commentary_items")).isEqualTo(1);
        assertThat(getProviders().<Integer>read(PROVIDER_B + ".poll.commentary.consecutiveFailures")).isEqualTo(1);
    }

    static Stream<Arguments> unusableCommentaryResponses() {
        String validItem = "{\"ballId\":\"inn1-12.5\",\"sequence\":77,\"revision\":1,\"innings\":1,"
                + "\"over\":12,\"ball\":5,\"text\":\"One run.\",\"occurredAt\":\"2026-10-22T14:04:00.000Z\"}";
        return Stream.of(
                Arguments.of("items missing", "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\"}"),
                Arguments.of("items is not a list", commentaryBody("\"none\"")),
                Arguments.of("a null item", commentaryBody("[" + validItem + ",null]")),
                Arguments.of("an item without ballId",
                        commentaryBody("[" + validItem + "," + validItem.replace("\"ballId\":\"inn1-12.5\",", "") + "]")),
                Arguments.of("an item with revision 0",
                        commentaryBody("[" + validItem + "," + validItem.replace("\"revision\":1", "\"revision\":0") + "]")),
                Arguments.of("an item without text",
                        commentaryBody("[" + validItem.replace("\"text\":\"One run.\",", "") + "]")),
                Arguments.of("a different match's list",
                        "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-9999\",\"items\":[" + validItem + "]}"));
    }

    @Test
    void aScoreResponseWithoutASnapshotIsValidAndChangesNothing() {
        providerB.score(15, 1, "live", 1, 98, 2, "12.4");
        poller.pollAll();

        providerB.scoreRespondsWith(200, "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\",\"snapshot\":null}");
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        assertThat(getProviders().<Integer>read(PROVIDER_B + ".poll.score.consecutiveFailures")).isZero();
    }

    @Test
    void anEmptyCommentaryListIsValidAndChangesNothing() {
        providerB.commentary(ball("inn1-12.4", 76, 1, 1, 12, 4, "Driven to long-on for four."));
        poller.pollAll();

        providerB.commentary();
        poller.pollAll();

        assertThat(clientBallIds()).containsExactly("inn1-12.4");
        assertThat(getProviders().<Integer>read(PROVIDER_B + ".poll.commentary.consecutiveFailures")).isZero();
    }

    @Test
    void unknownFieldsInAPollResponseAreIgnored() {
        providerB.scoreRespondsWith(200, "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\",\"venue\":\"Eden Park\","
                + "\"snapshot\":{\"sequence\":15,\"revision\":1,\"status\":\"live\",\"innings\":1,\"runs\":98,"
                + "\"wickets\":2,\"overs\":\"12.4\",\"asOf\":\"2026-10-22T14:03:11.000Z\",\"runRate\":7.8}}");

        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
    }

    private static String scoreBody(String snapshotJson) {
        return "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\",\"snapshot\":" + snapshotJson + "}";
    }

    private static String commentaryBody(String itemsJson) {
        return "{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\",\"items\":" + itemsJson + "}";
    }
}
