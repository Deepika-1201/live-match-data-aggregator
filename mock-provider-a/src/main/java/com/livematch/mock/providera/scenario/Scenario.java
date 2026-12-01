package com.livematch.mock.providera.scenario;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/**
 * A scripted run as written in a scenario JSON file: the events to deliver, in arrival order.
 *
 * <p>The order of {@code steps} is the order in which the webhook receives them. That is how a
 * scenario expresses out-of-order and delayed delivery without any timing or randomness: the
 * late event is simply listed after the one that overtook it.
 */
public record Scenario(
        @NotBlank String name,
        @Nullable String description,
        @NotEmpty List<@NotNull @Valid Step> steps) {

    /**
     * @param note  what this step demonstrates; printed while the scenario runs
     * @param event the webhook body to deliver
     */
    public record Step(@NotBlank String note, @NotNull @Valid PushEvent event) {
    }
}
