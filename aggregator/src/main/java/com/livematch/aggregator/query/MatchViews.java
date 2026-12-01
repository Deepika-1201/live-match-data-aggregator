package com.livematch.aggregator.query;

import java.time.Instant;
import java.util.List;

import com.livematch.aggregator.domain.MatchStatus;
import com.livematch.aggregator.domain.Provider;
import org.jspecify.annotations.Nullable;

/**
 * The JSON shapes of the client read API. Field order here is the field order in the response.
 *
 * <p>{@code source} is always the provider whose data is being served, and it is {@code null}
 * when no provider has sent that data yet.
 */
public final class MatchViews {

    private MatchViews() {
    }

    /** {@code GET /matches} */
    public record MatchList(List<MatchSummary> matches) {
    }

    /**
     * @param status {@code scheduled} until a provider has published a snapshot
     * @param score  {@code null} until a provider has published a snapshot
     */
    public record MatchSummary(String id, String title, MatchStatus status, @Nullable Score score) {
    }

    public record Score(int innings, int runs, int wickets, String overs) {
    }

    /** {@code GET /matches/{id}} */
    public record MatchDetail(
            String id,
            String title,
            MatchStatus status,
            @Nullable Score score,
            @Nullable Provider source,
            @Nullable Instant updatedAt) {
    }

    /**
     * {@code GET /matches/{id}/score}
     *
     * @param sequence     version of the served snapshot within {@code source}; not comparable
     *                     across providers
     * @param providerTime the provider's own timestamp for the snapshot
     * @param updatedAt    when the aggregator applied the snapshot
     */
    public record ScoreDetail(
            String matchId,
            MatchStatus status,
            @Nullable Integer innings,
            @Nullable Integer runs,
            @Nullable Integer wickets,
            @Nullable String overs,
            @Nullable Provider source,
            @Nullable Long sequence,
            @Nullable Integer revision,
            @Nullable Instant providerTime,
            @Nullable Instant updatedAt) {
    }

    /** {@code GET /matches/{id}/commentary}; {@code items} is in commentary sequence order. */
    public record Commentary(String matchId, @Nullable Provider source, List<CommentaryEntry> items) {
    }

    /** One logical ball: its newest applied revision. */
    public record CommentaryEntry(
            String ballId,
            long sequence,
            int revision,
            int innings,
            int over,
            int ball,
            String text,
            @Nullable Instant providerTime,
            Instant updatedAt) {
    }
}
