package com.livematch.aggregator.ingest.poll;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.livematch.aggregator.domain.Provider;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Remembers how the most recent polls went, per match, provider and resource.
 *
 * <p>Kept in memory on purpose. It describes this process's recent attempts, not match data,
 * so it starts empty after a restart and nothing about correctness depends on it.
 */
@Component
public class PollHealthRegistry {

    public record Key(String matchId, Provider provider, PollResource resource) {
    }

    /**
     * @param consecutiveFailures failed polls since the last successful one; 0 when healthy
     * @param lastError           reason of the most recent failure; {@code null} when healthy
     */
    public record PollHealth(
            Instant lastAttemptAt,
            @Nullable Instant lastSuccessAt,
            int consecutiveFailures,
            @Nullable String lastError) {
    }

    private final ConcurrentMap<Key, PollHealth> healthByKey = new ConcurrentHashMap<>();

    /** @return how many consecutive failures this success ended; 0 when the previous poll also succeeded */
    public int recordSuccess(Key key, Instant at) {
        PollHealth previous = healthByKey.put(key, new PollHealth(at, at, 0, null));
        return previous == null ? 0 : previous.consecutiveFailures();
    }

    /** @return the number of consecutive failures including this one */
    public int recordFailure(Key key, Instant at, String error) {
        PollHealth updated = healthByKey.compute(key, (ignored, previous) -> new PollHealth(
                at,
                previous == null ? null : previous.lastSuccessAt(),
                previous == null ? 1 : previous.consecutiveFailures() + 1,
                error));
        return updated.consecutiveFailures();
    }

    public Optional<PollHealth> find(Key key) {
        return Optional.ofNullable(healthByKey.get(key));
    }

    /** Forgets every recorded attempt. Tests call this so that one test's outages do not leak into the next. */
    public void clear() {
        healthByKey.clear();
    }
}
