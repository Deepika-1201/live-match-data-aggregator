package com.livematch.aggregator.store;

import java.time.Instant;

import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.domain.ScoreSnapshot;

/**
 * The snapshot currently stored for one provider of one match.
 *
 * @param appliedAt when the aggregator applied it
 */
public record StoredSnapshot(String matchId, Provider provider, ScoreSnapshot snapshot, Instant appliedAt) {
}
