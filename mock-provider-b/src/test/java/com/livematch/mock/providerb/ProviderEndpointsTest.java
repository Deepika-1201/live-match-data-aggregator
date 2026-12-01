package com.livematch.mock.providerb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Runs the mock in manual mode and steps through the bundled {@code full-match} scenario over
 * real HTTP. Each test jumps to the frames it needs, so nothing depends on timing.
 *
 * <p>Covers what the assignment requires the polling mock to support deterministically: an
 * unchanged response, a newer score, a new commentary item, a stale response and a temporary
 * error.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mock-provider-b.mode=manual")
class ProviderEndpointsTest {

    private static final String SCORE = "/provider/matches/b-match-1001/score";
    private static final String COMMENTARY = "/provider/matches/b-match-1001/commentary";

    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @BeforeEach
    void rewindToTheFirstFrame() {
        goTo(0);
    }

    @Test
    void theScoreResponseHasTheShapeGivenInTheAssignment() {
        Response score = get(SCORE);

        assertThat(score.status()).isEqualTo(200);
        assertThat(score.body()).isEqualTo("{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\","
                + "\"snapshot\":{\"sequence\":1,\"revision\":1,\"status\":\"scheduled\",\"innings\":1,\"runs\":0,"
                + "\"wickets\":0,\"overs\":\"0.0\",\"asOf\":\"2026-10-22T14:00:00.000Z\"}}");
    }

    @Test
    void theCommentaryResponseHasTheShapeGivenInTheAssignment() {
        goTo(2);

        Response commentary = get(COMMENTARY);

        assertThat(commentary.status()).isEqualTo(200);
        assertThat(commentary.body()).isEqualTo("{\"provider\":\"provider-b\",\"providerMatchId\":\"b-match-1001\","
                + "\"items\":[{\"ballId\":\"inn1-0.1\",\"sequence\":10,\"revision\":1,\"innings\":1,\"over\":0,\"ball\":1,"
                + "\"text\":\"Good length outside off, left alone. No run.\",\"occurredAt\":\"2026-10-22T14:01:00.000Z\"}]}");
    }

    @Test
    void commentaryIsAnEmptyListBeforeTheFirstBall() {
        assertThat(get(COMMENTARY).<List<Object>>read("$.items")).isEmpty();
    }

    @Test
    void aGetNeverMovesTheMatchForward() {
        String first = get(SCORE).body();

        for (int request = 0; request < 5; request++) {
            assertThat(get(SCORE).body()).isEqualTo(first);
            get(COMMENTARY);
        }
        assertThat(get("/control/state").<Integer>read("$.frame")).isZero();
    }

    // ---- an unchanged response ----

    @Test
    void aHoldFrameServesExactlyTheSameBodiesAsTheFrameBefore() {
        goTo(2);
        String scoreBefore = get(SCORE).body();
        String commentaryBefore = get(COMMENTARY).body();

        Response state = post("/control/advance");

        assertThat(state.<String>read("$.type")).isEqualTo("hold");
        assertThat(get(SCORE).body()).isEqualTo(scoreBefore);
        assertThat(get(COMMENTARY).body()).isEqualTo(commentaryBefore);
    }

    // ---- a newer score and a new commentary item ----

    @Test
    void aPublishFrameServesANewerScoreAndANewCommentaryItem() {
        goTo(3);
        Response scoreBefore = get(SCORE);
        List<String> ballsBefore = get(COMMENTARY).read("$.items[*].ballId");

        goTo(4);
        Response scoreAfter = get(SCORE);
        List<String> ballsAfter = get(COMMENTARY).read("$.items[*].ballId");

        assertThat(scoreBefore.<Integer>read("$.snapshot.sequence")).isEqualTo(3);
        assertThat(scoreAfter.<Integer>read("$.snapshot.sequence")).isEqualTo(4);
        assertThat(scoreAfter.<Integer>read("$.snapshot.runs")).isEqualTo(4);
        assertThat(scoreAfter.<String>read("$.snapshot.overs")).isEqualTo("0.2");
        assertThat(ballsBefore).containsExactly("inn1-0.1");
        assertThat(ballsAfter).containsExactly("inn1-0.1", "inn1-0.2");
    }

    // ---- a stale response ----

    @Test
    void aStaleFrameServesAnOlderTupleThanOneAlreadyServedUnderAMoreRecentTimestamp() {
        goTo(5);
        Response newest = get(SCORE);
        assertThat(newest.<Integer>read("$.snapshot.sequence")).isEqualTo(5);
        assertThat(newest.<String>read("$.snapshot.asOf")).isEqualTo("2026-10-22T14:02:30.000Z");

        Response state = post("/control/advance");
        Response stale = get(SCORE);

        assertThat(state.<String>read("$.type")).isEqualTo("stale");
        // The tuple and the scoreboard go back to (4, 1) = 4/0 ...
        assertThat(stale.status()).isEqualTo(200);
        assertThat(stale.<Integer>read("$.snapshot.sequence")).isEqualTo(4);
        assertThat(stale.<Integer>read("$.snapshot.revision")).isEqualTo(1);
        assertThat(stale.<Integer>read("$.snapshot.runs")).isEqualTo(4);
        assertThat(stale.<String>read("$.snapshot.overs")).isEqualTo("0.2");
        // ... while asOf is later than the asOf of the newer snapshot served just before.
        assertThat(stale.<String>read("$.snapshot.asOf")).isEqualTo("2026-10-22T14:03:00.000Z");
        // The commentary list is the older one too: the third ball is missing again.
        assertThat(get(COMMENTARY).<List<String>>read("$.items[*].ballId")).containsExactly("inn1-0.1", "inn1-0.2");

        // The provider's real state did not go back: the next frame continues from (5, 1).
        post("/control/advance");
        assertThat(get(SCORE).<Integer>read("$.snapshot.sequence")).isEqualTo(6);
        assertThat(get(COMMENTARY).<List<String>>read("$.items[*].ballId"))
                .containsExactly("inn1-0.1", "inn1-0.2", "inn1-0.3", "inn1-0.4");
    }

    // ---- a temporary error ----

    @Test
    void anErrorFrameAnswers503OnBothEndpointsAndTheNextPublishFrameRecovers() {
        goTo(8);
        assertThat(get(SCORE).status()).isEqualTo(503);
        assertThat(get(COMMENTARY).status()).isEqualTo(503);
        assertThat(get(SCORE).<String>read("$.error")).isEqualTo("temporarily unavailable");

        goTo(9);
        assertThat(get(SCORE).status()).isEqualTo(503);
        assertThat(get(COMMENTARY).status()).isEqualTo(503);

        goTo(10);
        assertThat(get(SCORE).status()).isEqualTo(200);
        assertThat(get(SCORE).<Integer>read("$.snapshot.sequence")).isEqualTo(7);
        assertThat(get(COMMENTARY).status()).isEqualTo(200);
        assertThat(get(COMMENTARY).<List<Object>>read("$.items")).hasSize(5);
    }

    // ---- corrections, gaps and the end of the match ----

    @Test
    void aCorrectionRaisesTheRevisionsAndKeepsOneItemPerBall() {
        goTo(11);
        assertThat(get(SCORE).<Integer>read("$.snapshot.revision")).isEqualTo(1);
        assertThat(get(SCORE).<Integer>read("$.snapshot.runs")).isEqualTo(9);
        String occurredAtBefore = get(COMMENTARY).read("$.items[5].occurredAt");

        goTo(12);
        Response score = get(SCORE);
        Response commentary = get(COMMENTARY);

        // Score correction: the same sequence with a higher revision.
        assertThat(score.<Integer>read("$.snapshot.sequence")).isEqualTo(8);
        assertThat(score.<Integer>read("$.snapshot.revision")).isEqualTo(2);
        assertThat(score.<Integer>read("$.snapshot.runs")).isEqualTo(11);
        // Commentary correction: the same ballId with a higher revision and new text.
        assertThat(commentary.<List<Object>>read("$.items")).hasSize(6);
        assertThat(commentary.<String>read("$.items[5].ballId")).isEqualTo("inn1-0.6");
        assertThat(commentary.<Integer>read("$.items[5].revision")).isEqualTo(2);
        assertThat(commentary.<String>read("$.items[5].text")).contains("Six");
        assertThat(commentary.<String>read("$.items[5].occurredAt")).isEqualTo(occurredAtBefore);
    }

    @Test
    void aBallCanBeMissingFromTheListAndAppearLater() {
        goTo(17);
        assertThat(get(COMMENTARY).<List<Integer>>read("$.items[*].sequence"))
                .containsExactly(10, 20, 30, 40, 50, 60, 70, 80, 100);
        assertThat(get(SCORE).<Integer>read("$.snapshot.sequence")).isEqualTo(14);

        goTo(18);
        assertThat(get(COMMENTARY).<List<Integer>>read("$.items[*].sequence"))
                .containsExactly(10, 20, 30, 40, 50, 60, 70, 80, 90, 100);
        // The late ball did not come with a new score.
        assertThat(get(SCORE).<Integer>read("$.snapshot.sequence")).isEqualTo(14);
    }

    @Test
    void theMatchEndsCompletedAndStaysOnTheLastFrame() {
        goTo(20);

        Response state = post("/control/advance");

        assertThat(state.<Integer>read("$.frame")).isEqualTo(20);
        assertThat(state.<Integer>read("$.lastFrame")).isEqualTo(20);
        Response score = get(SCORE);
        assertThat(score.<String>read("$.snapshot.status")).isEqualTo("completed");
        assertThat(score.<Integer>read("$.snapshot.innings")).isEqualTo(2);
        assertThat(score.<Integer>read("$.snapshot.runs")).isEqualTo(12);
        assertThat(score.<Integer>read("$.snapshot.wickets")).isEqualTo(1);
    }

    // ---- everything else ----

    @Test
    void anUnknownMatchIdIsNotFound() {
        assertThat(get("/provider/matches/b-match-9999/score").status()).isEqualTo(404);
        assertThat(get("/provider/matches/b-match-9999/commentary").status()).isEqualTo(404);
        // Provider A's id means nothing to Provider B.
        assertThat(get("/provider/matches/a-match-1001/score").status()).isEqualTo(404);
    }

    @Test
    void theControlEndpointsReportAndMoveTheCurrentFrame() {
        Response initial = get("/control/state");
        assertThat(initial.<String>read("$.scenario")).isEqualTo("full-match");
        assertThat(initial.<String>read("$.mode")).isEqualTo("manual");
        assertThat(initial.<Integer>read("$.frame")).isZero();
        assertThat(initial.<String>read("$.type")).isEqualTo("publish");
        assertThat(initial.<String>read("$.label")).isEqualTo("Match scheduled");

        assertThat(post("/control/advance").<Integer>read("$.frame")).isEqualTo(1);
        assertThat(post("/control/frame/8").<String>read("$.type")).isEqualTo("error");
        assertThat(get("/control/state").<Integer>read("$.frame")).isEqualTo(8);
    }

    @Test
    void jumpingToAFrameThatDoesNotExistIsRejected() {
        assertThat(post("/control/frame/21").status()).isEqualTo(400);
        assertThat(post("/control/frame/-1").status()).isEqualTo(400);
        assertThat(get("/control/state").<Integer>read("$.frame")).isZero();
    }

    private void goTo(int frame) {
        assertThat(post("/control/frame/" + frame).status()).isEqualTo(200);
    }

    private Response get(String path) {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build());
    }

    private Response post(String path) {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build());
    }

    private Response send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Response(int status, String body) {

        <T> T read(String jsonPath) {
            return JsonPath.read(body, jsonPath);
        }
    }
}
