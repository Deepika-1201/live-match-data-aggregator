package com.livematch.mock.providera.scenario;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/**
 * One webhook event, field for field as in the assignment. Field order here is the field order
 * in the JSON that is sent. {@code snapshot} or {@code commentary} is left out of the JSON when
 * the event does not carry it.
 *
 * @param occurredAt provider event time, sent exactly as written in the scenario file
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PushEvent(
        @NotBlank String provider,
        @NotBlank String deliveryId,
        @NotBlank String occurredAt,
        @NotBlank String providerMatchId,
        @Nullable @Valid Snapshot snapshot,
        @Nullable @Valid Commentary commentary) {

    public record Snapshot(
            long sequence,
            @Min(1) int revision,
            @NotBlank String status,
            @Min(1) int innings,
            @Min(0) int runs,
            @Min(0) int wickets,
            @NotNull String overs) {
    }

    public record Commentary(
            @NotBlank String ballId,
            long sequence,
            @Min(1) int revision,
            @Min(1) int innings,
            int over,
            int ball,
            @NotNull String text) {
    }
}
