package com.livematch.aggregator.ingest.poll;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import com.livematch.aggregator.config.AggregatorProperties;
import com.livematch.aggregator.config.AggregatorProperties.Database;
import com.livematch.aggregator.config.AggregatorProperties.MatchSeed;
import com.livematch.aggregator.config.AggregatorProperties.ProviderB;
import com.livematch.aggregator.config.AggregatorProperties.ProviderSeed;
import com.livematch.aggregator.domain.Provider;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ProviderBClientTest {

    @Test
    void aProviderThatIsNotRunningIsReportedAsAFetchFailure() throws IOException {
        ProviderBClient client = clientFor("http://localhost:" + aPortNothingListensOn());

        assertThatThrownBy(() -> client.fetchScore("b-match-1001"))
                .isInstanceOf(ProviderFetchException.class)
                .hasMessageContaining("provider unreachable");
        assertThatThrownBy(() -> client.fetchCommentary("b-match-1001"))
                .isInstanceOf(ProviderFetchException.class)
                .hasMessageContaining("provider unreachable");
    }

    private static ProviderBClient clientFor(String baseUrl) {
        AggregatorProperties properties = new AggregatorProperties(
                new Database(Path.of("unused.db"), 1),
                new ProviderB(
                        URI.create(baseUrl),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(1),
                        new ProviderB.Poll(false, Duration.ofSeconds(1))),
                List.of(new MatchSeed("match-1001", "Demo", List.of(new ProviderSeed(Provider.PROVIDER_B, "b-match-1001")))));
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        return new ProviderBClient(properties, JsonMapper.builder().build(), validator);
    }

    /** Binds a free port and releases it again, so that nothing is listening there. */
    private static int aPortNothingListensOn() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
