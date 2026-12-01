package com.livematch.aggregator.support;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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

    /** The client-facing id of the configured match. */
    protected static final String MATCH_ID = "match-1001";

    private static final Path DATABASE_FILE = TestDatabases.newDatabaseFile();

    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        registry.add("aggregator.database.path", DATABASE_FILE::toString);
        // Tests trigger polls by hand so that every step is deterministic.
        registry.add("aggregator.provider-b.poll.enabled", () -> false);
    }

    @Autowired
    protected JdbcClient jdbc;

    @Value("${local.server.port}")
    private int port;

    protected ApiClient api;

    @BeforeEach
    void startFromEmptyTables() {
        jdbc.sql("DELETE FROM score_snapshots").update();
        jdbc.sql("DELETE FROM commentary_items").update();
        jdbc.sql("DELETE FROM push_deliveries").update();
        api = new ApiClient(port);
    }

    /** Sends one Provider A webhook delivery. */
    protected ApiResponse push(PushEvent event) {
        return api.postJson("/webhooks/provider-a", event.json());
    }

    protected ApiResponse getScore() {
        return api.get("/matches/" + MATCH_ID + "/score");
    }

    protected ApiResponse getCommentary() {
        return api.get("/matches/" + MATCH_ID + "/commentary");
    }

    /** The score clients currently see, in the assignment's notation, for example {@code 10/1 in 1.1}. */
    protected String clientScore() {
        ApiResponse score = getScore();
        return "%s/%s in %s".formatted(score.<Object>read("$.runs"), score.<Object>read("$.wickets"), score.<Object>read("$.overs"));
    }

    /** Ball ids of the commentary clients currently see, in the order the API returns them. */
    protected List<String> clientBallIds() {
        return getCommentary().read("$.items[*].ballId");
    }

    /** Commentary texts clients currently see, in the order the API returns them. */
    protected List<String> clientCommentaryTexts() {
        return getCommentary().read("$.items[*].text");
    }

    protected int rowCount(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }
}
