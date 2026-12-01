package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static org.assertj.core.api.Assertions.assertThat;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.RunningAggregator;
import com.livematch.aggregator.support.StubProviderB;
import com.livematch.aggregator.support.TestDatabases;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * The primary provider is configuration, not code. This test starts the service with the
 * provider order reversed, so Provider B (the polled one) is the primary.
 */
class ConfiguredPrimaryTest {

    private static final StubProviderB providerB = StubProviderB.start();

    private static final String SCORE = "/matches/match-1001/score";

    @AfterAll
    static void stopStub() {
        providerB.stop();
    }

    @Test
    void withProviderBListedFirstItsDataIsServedAndItsOutageDoesNotFailOver() {
        try (RunningAggregator aggregator = RunningAggregator.start(
                TestDatabases.newDatabaseFile(),
                providerB.baseUrl(),
                "--aggregator.matches[0].id=match-1001",
                "--aggregator.matches[0].title=Provider B first",
                "--aggregator.matches[0].providers[0].name=provider-b",
                "--aggregator.matches[0].providers[0].provider-match-id=b-match-1001",
                "--aggregator.matches[0].providers[1].name=provider-a",
                "--aggregator.matches[0].providers[1].provider-match-id=a-match-1001")) {

            aggregator.push(delivery("d1").snapshot(40, 1, "live", 1, 98, 2, "12.4"));
            providerB.score(15, 1, "live", 1, 97, 2, "12.3");
            aggregator.pollProviderB();

            ApiResponse score = aggregator.api().get(SCORE);
            assertThat(score.<String>read("$.source")).isEqualTo("provider-b");
            assertThat(score.<Integer>read("$.runs")).isEqualTo(97);

            // The primary goes down while the secondary keeps moving. The read API keeps
            // serving the primary's last good score; there is no automatic failover.
            providerB.failWith(503);
            aggregator.pollProviderB();
            aggregator.push(delivery("d2").snapshot(41, 1, "live", 1, 120, 3, "15.0"));

            ApiResponse duringOutage = aggregator.api().get(SCORE);
            assertThat(duringOutage.status()).isEqualTo(200);
            assertThat(duringOutage.<String>read("$.source")).isEqualTo("provider-b");
            assertThat(duringOutage.<Integer>read("$.runs")).isEqualTo(97);

            // The secondary's newer data was stored all the same, ready for when it is needed.
            ApiResponse providers = aggregator.api().get("/matches/match-1001/providers");
            assertThat(providers.<String>read("$.providers[1].provider")).isEqualTo("provider-a");
            assertThat(providers.<Integer>read("$.providers[1].snapshot.runs")).isEqualTo(120);
        }
    }
}
