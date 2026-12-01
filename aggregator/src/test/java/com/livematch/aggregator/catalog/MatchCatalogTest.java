package com.livematch.aggregator.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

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
import org.junit.jupiter.api.Test;

class MatchCatalogTest {

    @Test
    void resolvesEachProviderMatchIdToTheClientMatch() {
        MatchCatalog catalog = catalogOf(defaultMatch());

        assertThat(catalog.resolve(Provider.PROVIDER_A, "a-match-1001"))
                .hasValueSatisfying(link -> assertThat(link.matchId()).isEqualTo("match-1001"));
        assertThat(catalog.resolve(Provider.PROVIDER_B, "b-match-1001"))
                .hasValueSatisfying(link -> assertThat(link.matchId()).isEqualTo("match-1001"));
    }

    @Test
    void doesNotResolveAnIdUnderTheWrongProvider() {
        MatchCatalog catalog = catalogOf(defaultMatch());

        assertThat(catalog.resolve(Provider.PROVIDER_B, "a-match-1001")).isEmpty();
        assertThat(catalog.resolve(Provider.PROVIDER_A, "unknown")).isEmpty();
    }

    @Test
    void precedenceFollowsTheOrderProvidersAreListedIn() {
        MatchCatalog providerAFirst = catalogOf(defaultMatch());
        MatchCatalog providerBFirst = catalogOf(new MatchSeed("match-1001", "Demo", List.of(
                new ProviderSeed(Provider.PROVIDER_B, "b-match-1001"),
                new ProviderSeed(Provider.PROVIDER_A, "a-match-1001"))));

        assertThat(providerAFirst.find("match-1001").orElseThrow().links())
                .extracting(ProviderLink::provider, ProviderLink::precedence)
                .containsExactly(
                        tuple(Provider.PROVIDER_A, 1),
                        tuple(Provider.PROVIDER_B, 2));
        assertThat(providerBFirst.find("match-1001").orElseThrow().links())
                .extracting(ProviderLink::provider, ProviderLink::precedence)
                .containsExactly(
                        tuple(Provider.PROVIDER_B, 1),
                        tuple(Provider.PROVIDER_A, 2));
    }

    @Test
    void listsTheMatchesAProviderFeeds() {
        MatchCatalog catalog = catalogOf(
                defaultMatch(),
                new MatchSeed("match-1002", "Push only", List.of(new ProviderSeed(Provider.PROVIDER_A, "a-match-1002"))));

        assertThat(catalog.linksFor(Provider.PROVIDER_B))
                .extracting(ProviderLink::providerMatchId)
                .containsExactly("b-match-1001");
        assertThat(catalog.linksFor(Provider.PROVIDER_A))
                .extracting(ProviderLink::providerMatchId)
                .containsExactly("a-match-1001", "a-match-1002");
    }

    @Test
    void unknownMatchIdIsEmpty() {
        assertThat(catalogOf(defaultMatch()).find("nope")).isEmpty();
    }

    @Test
    void rejectsTheSameMatchIdConfiguredTwice() {
        assertThatThrownBy(() -> catalogOf(
                defaultMatch(),
                new MatchSeed("match-1001", "Again", List.of(new ProviderSeed(Provider.PROVIDER_A, "a-match-2")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("match-1001");
    }

    @Test
    void rejectsAProviderListedTwiceForOneMatch() {
        assertThatThrownBy(() -> catalogOf(new MatchSeed("match-1001", "Demo", List.of(
                new ProviderSeed(Provider.PROVIDER_A, "a-match-1001"),
                new ProviderSeed(Provider.PROVIDER_A, "a-match-1002")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than once");
    }

    @Test
    void rejectsOneProviderMatchMappedToTwoClientMatches() {
        assertThatThrownBy(() -> catalogOf(
                defaultMatch(),
                new MatchSeed("match-1002", "Other", List.of(new ProviderSeed(Provider.PROVIDER_A, "a-match-1001")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("a-match-1001");
    }

    private static MatchSeed defaultMatch() {
        return new MatchSeed("match-1001", "Demo", List.of(
                new ProviderSeed(Provider.PROVIDER_A, "a-match-1001"),
                new ProviderSeed(Provider.PROVIDER_B, "b-match-1001")));
    }

    private static MatchCatalog catalogOf(MatchSeed... matches) {
        return new MatchCatalog(new AggregatorProperties(
                new Database(Path.of("unused.db"), 1),
                new ProviderB(
                        URI.create("http://localhost:8081"),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        new ProviderB.Poll(false, Duration.ofSeconds(1))),
                List.of(matches)));
    }
}
