package com.livematch.aggregator.catalog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.livematch.aggregator.config.AggregatorProperties;
import com.livematch.aggregator.config.AggregatorProperties.MatchSeed;
import com.livematch.aggregator.config.AggregatorProperties.ProviderSeed;
import com.livematch.aggregator.domain.Provider;
import org.springframework.stereotype.Component;

/**
 * The matches the service knows and how provider match ids map to them.
 *
 * <p>Built once at startup from configuration and immutable afterwards, so it is safe to read
 * from any thread. Configuration is the single source of truth: the database stores what
 * providers sent, this class stores which provider match feeds which client match and in which
 * order providers are trusted.
 */
@Component
public class MatchCatalog {

    private final Map<String, Match> matchesById;
    private final Map<ProviderMatchKey, ProviderLink> linksByProviderMatch;

    public MatchCatalog(AggregatorProperties properties) {
        Map<String, Match> matches = new LinkedHashMap<>();
        Map<ProviderMatchKey, ProviderLink> links = new HashMap<>();

        for (MatchSeed seed : properties.matches()) {
            List<ProviderLink> matchLinks = new ArrayList<>();
            Set<Provider> seenProviders = EnumSet.noneOf(Provider.class);

            for (ProviderSeed providerSeed : seed.providers()) {
                if (!seenProviders.add(providerSeed.name())) {
                    throw new IllegalStateException(
                            "Match '%s' lists provider '%s' more than once".formatted(seed.id(), providerSeed.name()));
                }
                // Position in the list is the precedence: first entry is 1, the primary.
                ProviderLink link = new ProviderLink(
                        seed.id(), providerSeed.name(), providerSeed.providerMatchId(), matchLinks.size() + 1);
                ProviderMatchKey key = new ProviderMatchKey(link.provider(), link.providerMatchId());
                if (links.putIfAbsent(key, link) != null) {
                    throw new IllegalStateException(
                            "Provider match '%s' of '%s' is mapped to more than one match"
                                    .formatted(link.providerMatchId(), link.provider()));
                }
                matchLinks.add(link);
            }

            if (matches.putIfAbsent(seed.id(), new Match(seed.id(), seed.title(), matchLinks)) != null) {
                throw new IllegalStateException("Match id '%s' is configured more than once".formatted(seed.id()));
            }
        }

        this.matchesById = Collections.unmodifiableMap(matches);
        this.linksByProviderMatch = Map.copyOf(links);
    }

    /** All known matches, in configuration order. */
    public Collection<Match> matches() {
        return matchesById.values();
    }

    public Optional<Match> find(String matchId) {
        return Optional.ofNullable(matchesById.get(matchId));
    }

    /** Resolves a provider's own match id to the link that names the client-facing match. */
    public Optional<ProviderLink> resolve(Provider provider, String providerMatchId) {
        return Optional.ofNullable(linksByProviderMatch.get(new ProviderMatchKey(provider, providerMatchId)));
    }

    /** Every match a provider feeds. The poller uses this to know what to poll. */
    public List<ProviderLink> linksFor(Provider provider) {
        return matchesById.values().stream()
                .flatMap(match -> match.links().stream())
                .filter(link -> link.provider() == provider)
                .toList();
    }

    private record ProviderMatchKey(Provider provider, String providerMatchId) {
    }
}
