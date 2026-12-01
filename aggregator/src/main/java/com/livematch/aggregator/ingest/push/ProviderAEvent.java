package com.livematch.aggregator.ingest.push;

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
 * A webhook event exactly as Provider A sends it. This class knows Provider A's field names;
 * nothing past {@link #toMatchUpdate()} does.
 *
 * <p>Unknown JSON fields are ignored so that the provider can add fields without breaking
 * ingestion. Missing or invalid known fields reject the whole event.
 *
 * @param occurredAt provider event time; kept for display, never used to decide what wins
 * @param snapshot   may be absent, for example on a commentary correction
 * @param commentary may be absent, for example on a status change
 */
public record ProviderAEvent(
        @NotBlank @Pattern(regexp = "provider-a", message = "must be 'provider-a'") String provider,
        @NotBlank String deliveryId,
        @Nullable Instant occurredAt,
        @NotBlank String providerMatchId,
        @Nullable @Valid Snapshot snapshot,
        @Nullable @Valid Commentary commentary) {

    public record Snapshot(
            @NotNull Long sequence,
            @NotNull @Min(1) Integer revision,
            @NotNull MatchStatus status,
            @NotNull @Min(1) Integer innings,
            @NotNull @Min(0) Integer runs,
            @NotNull @Min(0) Integer wickets,
            @NotNull String overs) {
    }

    public record Commentary(
            @NotBlank String ballId,
            @NotNull Long sequence,
            @NotNull @Min(1) Integer revision,
            @NotNull @Min(1) Integer innings,
            @NotNull Integer over,
            @NotNull Integer ball,
            @NotNull String text) {
    }

    /**
     * Converts the provider payload into the common internal model. Call only after validation
     * has passed.
     *
     * @throws InvalidEventException when the event carries neither a snapshot nor commentary
     */
    public MatchUpdate toMatchUpdate() {
        if (snapshot == null && commentary == null) {
            // Acknowledging an event we took nothing from would hide a provider bug, such as a
            // misspelled field name, and lose that update for good.
            throw new InvalidEventException("The event must carry a snapshot, a commentary item, or both.");
        }
        ScoreSnapshot scoreSnapshot = snapshot == null ? null : new ScoreSnapshot(
                snapshot.sequence(),
                snapshot.revision(),
                snapshot.status(),
                snapshot.innings(),
                snapshot.runs(),
                snapshot.wickets(),
                snapshot.overs(),
                occurredAt);
        List<CommentaryItem> items = commentary == null ? List.of() : List.of(new CommentaryItem(
                commentary.ballId(),
                commentary.sequence(),
                commentary.revision(),
                commentary.innings(),
                commentary.over(),
                commentary.ball(),
                commentary.text(),
                occurredAt));
        return new MatchUpdate(Provider.PROVIDER_A, providerMatchId, scoreSnapshot, items);
    }
}
