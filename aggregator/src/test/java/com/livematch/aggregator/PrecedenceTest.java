package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static com.livematch.aggregator.support.StubProviderB.ball;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

/**
 * One client view from two providers. The configured order is provider-a, then provider-b, so
 * Provider A is the primary here.
 */
class PrecedenceTest extends IntegrationTestBase {

    @Test
    void whenTheProvidersDisagreeThePrimaryProvidersScoreIsServed() {
        providerB.score(500, 1, "live", 1, 97, 2, "12.3");
        poller.pollAll();
        push(delivery("d1").snapshot(3, 1, "live", 1, 98, 2, "12.4"));

        // Provider A's sequence 3 is far below Provider B's 500. That is irrelevant: sequences
        // of different providers are never compared.
        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        assertThat(getScore().<String>read("$.source")).isEqualTo("provider-a");
        assertThat(getScore().<Integer>read("$.sequence")).isEqualTo(3);
    }

    @Test
    void aLaterUpdateFromTheSecondaryDoesNotTakeOver() {
        push(delivery("d1").snapshot(3, 1, "live", 1, 98, 2, "12.4"));

        providerB.score(501, 1, "completed", 2, 180, 7, "20.0");
        poller.pollAll();

        assertThat(clientScore()).isEqualTo("98/2 in 12.4");
        assertThat(getScore().<String>read("$.status")).isEqualTo("live");
        assertThat(api.get("/matches").<String>read("$.matches[0].status")).isEqualTo("live");
    }

    @Test
    void theSecondaryIsServedOnlyUntilThePrimaryHasData() {
        providerB.score(500, 1, "live", 1, 97, 2, "12.3");
        poller.pollAll();
        assertThat(clientScore()).isEqualTo("97/2 in 12.3");
        assertThat(getScore().<String>read("$.source")).isEqualTo("provider-b");
        assertThat(api.get("/matches/" + MATCH_ID).<String>read("$.source")).isEqualTo("provider-b");

        push(delivery("d1").snapshot(1, 1, "live", 1, 90, 2, "12.0"));

        assertThat(clientScore()).isEqualTo("90/2 in 12.0");
        assertThat(getScore().<String>read("$.source")).isEqualTo("provider-a");
        assertThat(api.get("/matches/" + MATCH_ID).<String>read("$.source")).isEqualTo("provider-a");
    }

    @Test
    void whenBothProvidersHaveCommentaryOnlyThePrimaryProvidersListIsServed() {
        providerB.commentary(
                ball("inn1-0.1", 10, 1, 1, 0, 1, "B: first"),
                ball("inn1-0.2", 20, 1, 1, 0, 2, "B: second"),
                ball("inn1-0.3", 30, 1, 1, 0, 3, "B: third"));
        poller.pollAll();
        push(delivery("d1").ball("inn1-0.1", 1, 1, 1, 0, 1, "A: first"));

        // The two lists are never merged or interleaved.
        assertThat(clientCommentaryTexts()).containsExactly("A: first");
        assertThat(getCommentary().<String>read("$.source")).isEqualTo("provider-a");
    }

    @Test
    void scoreAndCommentaryAreResolvedIndependently() {
        // Provider A has sent a score but no ball yet. Provider B has sent both.
        push(delivery("d1").snapshot(1, 1, "live", 1, 0, 0, "0.0"));
        providerB.score(500, 1, "live", 1, 4, 0, "0.1");
        providerB.commentary(ball("inn1-0.1", 10, 1, 1, 0, 1, "B: first"));
        poller.pollAll();

        assertThat(getScore().<String>read("$.source")).isEqualTo("provider-a");
        assertThat(clientScore()).isEqualTo("0/0 in 0.0");
        assertThat(getCommentary().<String>read("$.source")).isEqualTo("provider-b");
        assertThat(clientCommentaryTexts()).containsExactly("B: first");
    }

    @Test
    void theSameBallIdFromBothProvidersIsStoredOncePerProviderAndNeverMixed() {
        providerB.commentary(ball("inn1-0.1", 10, 5, 1, 0, 1, "B: fifth wording"));
        poller.pollAll();
        push(delivery("d1").ball("inn1-0.1", 1, 1, 1, 0, 1, "A: first wording"));

        // Provider B's revision 5 of "inn1-0.1" does not replace Provider A's revision 1 of it.
        assertThat(clientCommentaryTexts()).containsExactly("A: first wording");
        assertThat(getCommentary().<Integer>read("$.items[0].revision")).isEqualTo(1);
        assertThat(rowCount("commentary_items")).isEqualTo(2);
    }

    @Test
    void whatBothProvidersSentIsStoredEvenThoughOnlyOneIsServed() {
        providerB.score(500, 1, "live", 1, 97, 2, "12.3");
        providerB.commentary(ball("inn1-12.3", 75, 1, 1, 12, 3, "B: defended"));
        poller.pollAll();
        push(delivery("d1").snapshot(3, 1, "live", 1, 98, 2, "12.4").ball("inn1-12.4", 3, 1, 1, 12, 4, "A: four"));

        ApiResponse providers = getProviders();

        assertThat(providers.status()).isEqualTo(200);
        assertThat(providers.<List<String>>read("$.providers[*].provider")).containsExactly("provider-a", "provider-b");
        assertThat(providers.<List<String>>read("$.providers[*].providerMatchId"))
                .containsExactly("a-match-1001", "b-match-1001");
        assertThat(providers.<List<Integer>>read("$.providers[*].precedence")).containsExactly(1, 2);

        assertThat(providers.<Boolean>read("$.providers[0].servesScore")).isTrue();
        assertThat(providers.<Boolean>read("$.providers[0].servesCommentary")).isTrue();
        assertThat(providers.<Integer>read("$.providers[0].snapshot.runs")).isEqualTo(98);
        assertThat(providers.<Integer>read("$.providers[0].commentaryCount")).isEqualTo(1);
        assertThat(providers.<Object>read("$.providers[0].poll")).isNull();

        assertThat(providers.<Boolean>read("$.providers[1].servesScore")).isFalse();
        assertThat(providers.<Boolean>read("$.providers[1].servesCommentary")).isFalse();
        assertThat(providers.<Integer>read("$.providers[1].snapshot.sequence")).isEqualTo(500);
        assertThat(providers.<Integer>read("$.providers[1].snapshot.runs")).isEqualTo(97);
        assertThat(providers.<Integer>read("$.providers[1].commentaryCount")).isEqualTo(1);
        assertThat(providers.<Integer>read("$.providers[1].poll.score.consecutiveFailures")).isZero();
    }

    @Test
    void anOutageOfTheSecondaryDoesNotChangeWhatIsServed() {
        push(delivery("d1").snapshot(3, 1, "live", 1, 98, 2, "12.4").ball("inn1-12.4", 3, 1, 1, 12, 4, "A: four"));
        String score = getScore().body();
        String commentary = getCommentary().body();

        providerB.failWith(503);
        poller.pollAll();

        assertThat(getScore().body()).isEqualTo(score);
        assertThat(getCommentary().body()).isEqualTo(commentary);
    }

    @Test
    void providerStateOfAnUnknownMatchIsNotFound() {
        assertThat(api.get("/matches/no-such-match/providers").status()).isEqualTo(404);
    }
}
