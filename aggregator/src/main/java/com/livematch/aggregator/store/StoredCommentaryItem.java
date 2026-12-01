package com.livematch.aggregator.store;

import java.time.Instant;

import com.livematch.aggregator.domain.CommentaryItem;

/**
 * One stored ball: the newest applied revision of it.
 *
 * @param appliedAt when the aggregator applied that revision
 */
public record StoredCommentaryItem(CommentaryItem item, Instant appliedAt) {
}
