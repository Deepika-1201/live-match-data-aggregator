package com.livematch.aggregator.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

/** The SQLite settings the design relies on are really in effect on pooled connections. */
class DatabaseConfigTest extends IntegrationTestBase {

    @Test
    void usesWriteAheadLoggingSoReadersAreNotBlockedByTheWriter() {
        assertThat(pragma("journal_mode")).isEqualToIgnoringCase("wal");
    }

    @Test
    void flushesEveryCommitToDisk() {
        // 2 is SQLite's numeric value for synchronous = FULL.
        assertThat(pragma("synchronous")).isEqualTo("2");
    }

    @Test
    void writersWaitForTheLockInsteadOfFailingImmediately() {
        assertThat(pragma("busy_timeout")).isEqualTo("5000");
    }

    private String pragma(String name) {
        return jdbc.sql("PRAGMA " + name).query(String.class).single();
    }
}
