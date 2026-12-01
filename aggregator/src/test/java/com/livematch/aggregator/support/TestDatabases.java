package com.livematch.aggregator.support;

import java.nio.file.Path;
import java.util.UUID;

/** Hands out fresh SQLite file locations under {@code target/test-db}; {@code mvn clean} removes them. */
public final class TestDatabases {

    private TestDatabases() {
    }

    public static Path newDatabaseFile() {
        return Path.of("target", "test-db", UUID.randomUUID().toString(), "aggregator.db").toAbsolutePath();
    }
}
