package com.livematch.mock.providerb.scenario;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/**
 * A scripted match as written in a scenario JSON file: an ordered list of frames. A frame is
 * one state of the provider that a poll can observe.
 *
 * @param startsAt        provider time of frame 0
 * @param secondsPerFrame provider time between two frames; timestamps in responses are derived
 *                        from these two values, never from the wall clock, so they are the
 *                        same on every run
 */
public record Scenario(
        @NotBlank String name,
        @Nullable String description,
        @NotBlank String providerMatchId,
        @NotNull Instant startsAt,
        @Min(1) int secondsPerFrame,
        @NotEmpty List<@NotNull @Valid FrameSpec> frames) {

    public enum FrameType {

        /** The provider publishes something new: a newer snapshot, new balls, corrections. */
        @JsonProperty("publish") PUBLISH,

        /** Nothing happened. The responses are identical to the previous good ones. */
        @JsonProperty("hold") HOLD,

        /**
         * The provider answers with what it served {@code framesBack} frames ago, stamped with
         * a fresh {@code asOf}: an old snapshot tuple under a recent timestamp.
         */
        @JsonProperty("stale") STALE,

        /** Both endpoints answer with an HTTP error status. */
        @JsonProperty("error") ERROR
    }

    /**
     * @param snapshot   {@code publish} only: the new scoreboard, when the score changed
     * @param commentary {@code publish} only: new balls, or corrections of earlier balls
     * @param framesBack {@code stale} only: how many frames back the served state is taken from
     * @param status     {@code error} only: the HTTP status to answer with; 503 when omitted
     */
    public record FrameSpec(
            @NotBlank String label,
            @NotNull FrameType type,
            @Nullable @Valid SnapshotSpec snapshot,
            @Nullable List<@NotNull @Valid BallSpec> commentary,
            @Nullable Integer framesBack,
            @Nullable Integer status) {
    }

    public record SnapshotSpec(
            long sequence,
            @Min(1) int revision,
            @NotBlank String status,
            @Min(1) int innings,
            @Min(0) int runs,
            @Min(0) int wickets,
            @NotNull String overs) {
    }

    public record BallSpec(
            @NotBlank String ballId,
            long sequence,
            @Min(1) int revision,
            @Min(1) int innings,
            int over,
            int ball,
            @NotNull String text) {
    }
}
