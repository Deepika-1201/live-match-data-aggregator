package com.livematch.aggregator.store;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * SQLite has no timestamp type, so instants are stored as ISO-8601 text in UTC. They are kept
 * for display and diagnostics only; no rule in the system orders anything by time.
 */
final class SqlTime {

    private SqlTime() {
    }

    static @Nullable String toText(@Nullable Instant instant) {
        return instant == null ? null : instant.toString();
    }

    static @Nullable Instant fromText(@Nullable String text) {
        return text == null ? null : Instant.parse(text);
    }
}
