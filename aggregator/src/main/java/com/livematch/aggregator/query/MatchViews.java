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

    /** {@code GET /matches/{id}/providers}; {@code providers} is in precedence order. */
    public record ProviderStates(String matchId, List<ProviderState> providers) {
    }

    /**
     * Everything stored for one provider of one match, whether or not it is the one being served.
     *
     * @param precedence       1 for the primary provider
     * @param servesScore      whether {@code /score} is currently answered from this provider
     * @param servesCommentary whether {@code /commentary} is currently answered from this provider
     * @param snapshot         the provider's stored snapshot, or {@code null} when it has sent none
     * @param poll             outcome of the latest polls; {@code null} for a push provider
     */
    public record ProviderState(
            Provider provider,
            String providerMatchId,
            int precedence,
            boolean servesScore,
            boolean servesCommentary,
            @Nullable SnapshotState snapshot,
            int commentaryCount,
            @Nullable PollState poll) {
    }

    public record SnapshotState(
            long sequence,
            int revision,
            MatchStatus status,
            int innings,
            int runs,
            int wickets,
            String overs,
            @Nullable Instant providerTime,
            Instant updatedAt) {
    }

    /** Each side is {@code null} until this process has polled that resource at least once. */
    public record PollState(@Nullable PollAttempts score, @Nullable PollAttempts commentary) {
    }

    /**
     * @param consecutiveFailures failed polls since the last successful one; 0 when healthy
     * @param lastError           reason of the most recent failure; {@code null} when healthy
     */
    public record PollAttempts(
            Instant lastAttemptAt,
            @Nullable Instant lastSuccessAt,
            int consecutiveFailures,
            @Nullable String lastError) {
    }
}
