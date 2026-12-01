package com.livematch.aggregator.catalog;

import com.livematch.aggregator.domain.Provider;

/**
 * Says that {@code providerMatchId} at {@code provider} is the client-facing match
 * {@code matchId}.
 *
 * @param precedence 1 for the primary provider of the match, 2 for the next one, and so on
 */
public record ProviderLink(String matchId, Provider provider, String providerMatchId, int precedence) {
}
