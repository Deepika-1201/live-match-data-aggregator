package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The shape of the client read API. */
class ReadApiTest extends IntegrationTestBase {

    @Test
    void aKnownMatchWithNoDataYetIsListedAsScheduledWithoutAScore() {
        ApiResponse matches = api.get("/matches");

        assertThat(matches.status()).isEqualTo(200);
        assertThat(matches.contentType()).startsWith("application/json");
        assertThat(matches.<List<String>>read("$.matches[*].id")).containsExactly(MATCH_ID);
        assertThat(matches.<String>read("$.matches[0].title")).isEqualTo("Falcons vs Titans - Super Over");
        assertThat(matches.<String>read("$.matches[0].status")).isEqualTo("scheduled");
        assertThat(matches.<Object>read("$.matches[0].score")).isNull();
    }

    @Test
    void theMatchListCarriesStatusAndASummaryScoreOnceOneExists() {
        push(delivery("d1").snapshot(42, 1, "live", 1, 98, 2, "12.4"));

        ApiResponse matches = api.get("/matches");

        assertThat(matches.<String>read("$.matches[0].status")).isEqualTo("live");
        assertThat(matches.<Integer>read("$.matches[0].score.innings")).isEqualTo(1);
        assertThat(matches.<Integer>read("$.matches[0].score.runs")).isEqualTo(98);
        assertThat(matches.<Integer>read("$.matches[0].score.wickets")).isEqualTo(2);
        assertThat(matches.<String>read("$.matches[0].score.overs")).isEqualTo("12.4");
    }

    @Test
    void oneMatchIncludesCurrentStatusAndScore() {
        push(delivery("d1").snapshot(42, 1, "live", 1, 98, 2, "12.4"));

        ApiResponse match = api.get("/matches/" + MATCH_ID);

        assertThat(match.status()).isEqualTo(200);
        assertThat(match.<String>read("$.id")).isEqualTo(MATCH_ID);
        assertThat(match.<String>read("$.title")).isEqualTo("Falcons vs Titans - Super Over");
        assertThat(match.<String>read("$.status")).isEqualTo("live");
        assertThat(match.<Integer>read("$.score.runs")).isEqualTo(98);
        assertThat(match.<Integer>read("$.score.wickets")).isEqualTo(2);
        assertThat(match.<String>read("$.score.overs")).isEqualTo("12.4");
        assertThat(match.<String>read("$.source")).isEqualTo("provider-a");
        assertThat(match.<String>read("$.updatedAt")).isNotBlank();
    }

    @Test
    void oneMatchWithNoDataYetHasNoScoreAndNoSource() {
        ApiResponse match = api.get("/matches/" + MATCH_ID);

        assertThat(match.status()).isEqualTo(200);
        assertThat(match.<String>read("$.status")).isEqualTo("scheduled");
        assertThat(match.<Object>read("$.score")).isNull();
        assertThat(match.<Object>read("$.source")).isNull();
        assertThat(match.<Object>read("$.updatedAt")).isNull();
    }

    @Test
    void theScoreEndpointReturnsStatusInningsRunsWicketsAndOvers() {
        push(delivery("d1")
                .occurredAt("2026-10-22T14:03:11.000Z")
                .snapshot(42, 1, "live", 1, 98, 2, "12.4"));

        ApiResponse score = getScore();

        assertThat(score.status()).isEqualTo(200);
        assertThat(score.<String>read("$.matchId")).isEqualTo(MATCH_ID);
        assertThat(score.<String>read("$.status")).isEqualTo("live");
        assertThat(score.<Integer>read("$.innings")).isEqualTo(1);
        assertThat(score.<Integer>read("$.runs")).isEqualTo(98);
        assertThat(score.<Integer>read("$.wickets")).isEqualTo(2);
        assertThat(score.<String>read("$.overs")).isEqualTo("12.4");
        assertThat(score.<String>read("$.source")).isEqualTo("provider-a");
        assertThat(score.<Integer>read("$.sequence")).isEqualTo(42);
        assertThat(score.<Integer>read("$.revision")).isEqualTo(1);
        assertThat(score.<String>read("$.providerTime")).isEqualTo("2026-10-22T14:03:11Z");
        assertThat(score.<String>read("$.updatedAt")).isNotBlank();
    }

    @Test
    void theScoreEndpointBeforeAnySnapshotReportsScheduledAndNoNumbers() {
        ApiResponse score = getScore();

        assertThat(score.status()).isEqualTo(200);
        assertThat(score.<String>read("$.status")).isEqualTo("scheduled");
        assertThat(score.<Object>read("$.innings")).isNull();
        assertThat(score.<Object>read("$.runs")).isNull();
        assertThat(score.<Object>read("$.wickets")).isNull();
        assertThat(score.<Object>read("$.overs")).isNull();
        assertThat(score.<Object>read("$.source")).isNull();
    }

    @Test
    void oversIsReturnedExactlyAsTheProviderSentIt() {
        push(delivery("d1").snapshot(1, 1, "live", 1, 0, 0, "012.40 ov"));

        assertThat(getScore().<String>read("$.overs")).isEqualTo("012.40 ov");
    }

    @Test
    void commentaryIsEmptyBeforeAnyBallIsStored() {
        ApiResponse commentary = getCommentary();

        assertThat(commentary.status()).isEqualTo(200);
        assertThat(commentary.<String>read("$.matchId")).isEqualTo(MATCH_ID);
        assertThat(commentary.<List<Object>>read("$.items")).isEmpty();
        assertThat(commentary.<Object>read("$.source")).isNull();
    }

    @Test
    void aCommentaryEntryCarriesTheStoredBall() {
        push(delivery("d1")
                .occurredAt("2026-10-22T14:03:11.000Z")
                .ball("inn1-12.4", 42, 1, 1, 12, 4, "Full and straight, driven to long-on for four."));

        ApiResponse commentary = getCommentary();

        assertThat(commentary.<String>read("$.source")).isEqualTo("provider-a");
        assertThat(commentary.<List<Object>>read("$.items")).hasSize(1);
        assertThat(commentary.<String>read("$.items[0].ballId")).isEqualTo("inn1-12.4");
        assertThat(commentary.<Integer>read("$.items[0].sequence")).isEqualTo(42);
        assertThat(commentary.<Integer>read("$.items[0].revision")).isEqualTo(1);
        assertThat(commentary.<Integer>read("$.items[0].innings")).isEqualTo(1);
        assertThat(commentary.<Integer>read("$.items[0].over")).isEqualTo(12);
        assertThat(commentary.<Integer>read("$.items[0].ball")).isEqualTo(4);
        assertThat(commentary.<String>read("$.items[0].text"))
                .isEqualTo("Full and straight, driven to long-on for four.");
        assertThat(commentary.<String>read("$.items[0].providerTime")).isEqualTo("2026-10-22T14:03:11Z");
        assertThat(commentary.<String>read("$.items[0].updatedAt")).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/matches/no-such-match",
            "/matches/no-such-match/score",
            "/matches/no-such-match/commentary",
            // A provider's match id is not a client match id.
            "/matches/a-match-1001",
            "/matches/b-match-1001/score"})
    void anUnknownMatchIdIsAClientError(String path) {
        ApiResponse response = api.get(path);

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.contentType()).startsWith("application/problem+json");
        assertThat(response.<String>read("$.title")).isEqualTo("Unknown match");
        assertThat(response.<Integer>read("$.status")).isEqualTo(404);
    }

    @Test
    void anUnknownPathIsNotFound() {
        assertThat(api.get("/no-such-path").status()).isEqualTo(404);
    }
}
