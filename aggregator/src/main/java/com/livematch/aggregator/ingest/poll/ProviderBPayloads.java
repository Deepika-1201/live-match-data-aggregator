package com.livematch.aggregator.ingest.poll;

import java.time.Instant;
import java.util.List;

import com.livematch.aggregator.domain.CommentaryItem;
import com.livematch.aggregator.domain.MatchStatus;
import com.livematch.aggregator.domain.MatchUpdate;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.domain.ScoreSnapshot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Provider B's two responses exactly as it sends them. These records know Provider B's field
 * names; nothing past {@code toMatchUpdate()} does. Unknown JSON fields are ignored.
 */
public final class ProviderBPayloads {

    private ProviderBPayloads() {
    }

    /** What both responses have in common, so the client can check them the same way. */
    public interface Response {

        String providerMatchId();
    }

    /**
     * {@code GET /provider/matches/{id}/score}
     *
     * @param snapshot the current scoreboard; {@code null} means the provider has none yet
     */
    public record ScoreResponse(
            @NotBlank @Pattern(regexp = "provider-b", message = "must be 'provider-b'") String provider,
            @NotBlank String providerMatchId,
            @Nullable @Valid Snapshot snapshot) implements Response {

        public MatchUpdate toMatchUpdate() {
            ScoreSnapshot scoreSnapshot = snapshot == null ? null : new ScoreSnapshot(
                    snapshot.sequence(),
                    snapshot.revision(),
                    snapshot.status(),
                    snapshot.innings(),
                    snapshot.runs(),
                    snapshot.wickets(),
                    snapshot.overs(),
                    snapshot.asOf());
            return new MatchUpdate(Provider.PROVIDER_B, providerMatchId, scoreSnapshot, List.of());
        }
    }

    /** @param asOf provider timestamp; kept for display, never used to decide what wins */
    public record Snapshot(
            @NotNull Long sequence,
            @NotNull @Min(1) Integer revision,
            @NotNull MatchStatus status,
            @NotNull @Min(1) Integer innings,
            @NotNull @Min(0) Integer runs,
            @NotNull @Min(0) Integer wickets,
            @NotNull String overs,
            @Nullable Instant asOf) {
    }

    /** {@code GET /provider/matches/{id}/commentary}: the full list every time. */
    public record CommentaryResponse(
            @NotBlank @Pattern(regexp = "provider-b", message = "must be 'provider-b'") String provider,
            @NotBlank String providerMatchId,
            @NotNull List<@NotNull @Valid Item> items) implements Response {

        public MatchUpdate toMatchUpdate() {
            List<CommentaryItem> commentary = items.stream()
                    .map(item -> new CommentaryItem(
                            item.ballId(),
                            item.sequence(),
                            item.revision(),
                            item.innings(),
                            item.over(),
                            item.ball(),
                            item.text(),
                            item.occurredAt()))
                    .toList();
            return MatchUpdate.ofCommentary(Provider.PROVIDER_B, providerMatchId, commentary);
        }
    }

    /** @param occurredAt provider timestamp; kept for display, never used to decide what wins */
    public record Item(
            @NotBlank String ballId,
            @NotNull Long sequence,
            @NotNull @Min(1) Integer revision,
            @NotNull @Min(1) Integer innings,
            @NotNull Integer over,
            @NotNull Integer ball,
            @NotNull String text,
            @Nullable Instant occurredAt) {
    }
}
