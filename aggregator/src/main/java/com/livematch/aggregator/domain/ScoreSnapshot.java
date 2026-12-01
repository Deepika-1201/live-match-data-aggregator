package com.livematch.aggregator.domain;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * A provider's complete scoreboard at one moment. It is a full state, not a delta.
 *
 * <p>{@code (sequence, revision)} is the version of the snapshot within one provider and one
 * match. A snapshot replaces the stored one only when its version is strictly greater,
 * comparing {@code sequence} first. That rule is enforced in SQL by
 * {@code ScoreSnapshotRepository.applyIfNewer}.
 *
 * @param overs        opaque provider string such as {@code "12.4"}; stored and returned unchanged
 * @param providerTime the provider's own timestamp ({@code occurredAt} on push, {@code asOf} on
 *                     poll); informational only and never used to decide which snapshot wins
 */
public record ScoreSnapshot(
        long sequence,
        int revision,
        MatchStatus status,
        int innings,
        int runs,
        int wickets,
        String overs,
        @Nullable Instant providerTime) {
}
