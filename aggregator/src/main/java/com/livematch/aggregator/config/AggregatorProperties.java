package com.livematch.aggregator.config;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import com.livematch.aggregator.domain.Provider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Everything configurable about the aggregator, bound from {@code aggregator.*} in
 * {@code application.yml}. A missing or invalid value stops the application at startup.
 */
@Validated
@ConfigurationProperties(prefix = "aggregator")
public record AggregatorProperties(
        @NotNull @Valid Database database,
        @NotNull @Valid ProviderB providerB,
        @NotEmpty List<@Valid MatchSeed> matches) {

    /**
     * @param path     SQLite database file; parent directories are created when missing
     * @param poolSize number of pooled connections; SQLite still allows only one writer at a time
     */
    public record Database(@NotNull Path path, @Min(1) int poolSize) {
    }

    /**
     * @param baseUrl        where Provider B is reachable, for example {@code http://localhost:8081}
     * @param connectTimeout how long to wait for the TCP connection
     * @param requestTimeout how long to wait for a complete response
     */
    public record ProviderB(
            @NotNull URI baseUrl,
            @NotNull Duration connectTimeout,
            @NotNull Duration requestTimeout,
            @NotNull @Valid Poll poll) {

        /**
         * @param enabled  whether the background poller runs; tests switch it off and poll by hand
         * @param interval pause between the end of one poll cycle and the start of the next
         */
        public record Poll(boolean enabled, @NotNull Duration interval) {
        }
    }

    /**
     * One client-facing match and the provider matches that feed it.
     *
     * @param id        the match id clients see
     * @param providers provider mappings in precedence order; the first one is the primary
     */
    public record MatchSeed(
            @NotBlank String id,
            @NotBlank String title,
            @NotEmpty List<@Valid ProviderSeed> providers) {
    }

    /** Maps one provider's match id to the client-facing match it belongs to. */
    public record ProviderSeed(@NotNull Provider name, @NotBlank String providerMatchId) {
    }
}
