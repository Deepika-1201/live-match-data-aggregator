package com.livematch.aggregator.domain;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * The common internal model. Both ingestion paths turn their provider-specific payload into a
 * {@code MatchUpdate}, and from here on the push path and the poll path share the same code.
 *
 * @param snapshot   the provider's scoreboard, or {@code null} when the update carries none
 * @param commentary zero or more commentary items; one for a push event, the full list for a poll
 */
public record MatchUpdate(
        Provider provider,
        String providerMatchId,
        @Nullable ScoreSnapshot snapshot,
        List<CommentaryItem> commentary) {

    public MatchUpdate {
        commentary = List.copyOf(commentary);
    }

    public static MatchUpdate ofSnapshot(Provider provider, String providerMatchId, ScoreSnapshot snapshot) {
        return new MatchUpdate(provider, providerMatchId, snapshot, List.of());
    }

    public static MatchUpdate ofCommentary(Provider provider, String providerMatchId, List<CommentaryItem> items) {
        return new MatchUpdate(provider, providerMatchId, null, items);
    }
}
