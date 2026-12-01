package com.livematch.aggregator.domain;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * One logical ball of commentary from one provider.
 *
 * <p>{@code ballId} identifies the ball within a provider and a match. A correction keeps the
 * same {@code ballId} and carries a higher {@code revision}; a higher revision replaces the
 * stored item, an equal or lower one is ignored. That rule is enforced in SQL by
 * {@code CommentaryRepository.applyIfNewerRevision}.
 *
 * @param sequence     display order among this provider's balls; gaps are allowed
 * @param over         descriptive only, never validated against the score
 * @param ball         descriptive only, never validated against the score
 * @param text         commentary text, stored as given
 * @param providerTime the provider's own timestamp; informational only
 */
public record CommentaryItem(
        String ballId,
        long sequence,
        int revision,
        int innings,
        int over,
        int ball,
        String text,
        @Nullable Instant providerTime) {
}
