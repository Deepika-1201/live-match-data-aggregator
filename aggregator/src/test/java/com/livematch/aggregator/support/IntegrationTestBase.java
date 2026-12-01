package com.livematch.aggregator.support;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class for tests that run the real application: real HTTP server on a random port and a
 * real SQLite file under {@code target/test-db}.
 *
 * <p>Every subclass shares one application instance, which keeps the suite fast. Each test
 * starts from empty tables.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTestBase {

    private static final Path DATABASE_FILE = TestDatabases.newDatabaseFile();

    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        registry.add("aggregator.database.path", DATABASE_FILE::toString);
        // Tests trigger polls by hand so that every step is deterministic.
        registry.add("aggregator.provider-b.poll.enabled", () -> false);
    }

    @Autowired
    protected JdbcClient jdbc;

    @BeforeEach
    void startFromEmptyTables() {
        jdbc.sql("DELETE FROM score_snapshots").update();
        jdbc.sql("DELETE FROM commentary_items").update();
        jdbc.sql("DELETE FROM push_deliveries").update();
    }
}
