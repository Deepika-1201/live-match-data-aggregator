package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static com.livematch.aggregator.support.StubProviderB.ball;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.RunningAggregator;
import com.livematch.aggregator.support.StubProviderB;
import com.livematch.aggregator.support.TestDatabases;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A restart against the same database. Each test starts the service, ingests, shuts it down,
 * starts a brand-new instance on the same SQLite file and looks at it through the read API.
 */
class RestartTest {

    private static final StubProviderB providerB = StubProviderB.start();

    private static final String MATCH = "/matches/match-1001";

    private Path database;

    @BeforeEach
    void freshDatabase() {
        database = TestDatabases.newDatabaseFile();
        providerB.reset();
    }

    @AfterAll
    static void stopStub() {
        providerB.stop();
    }

    @Test
    void scoreStatusAndCommentaryFromBothProvidersSurviveARestart() {
        String matchList;
        String match;
        String score;
        String commentary;

        try (RunningAggregator beforeRestart = RunningAggregator.start(database, providerB.baseUrl())) {
            ingestBeforeRestart(beforeRestart);

            matchList = beforeRestart.api().get("/matches").body();
            match = beforeRestart.api().get(MATCH).body();
            score = beforeRestart.api().get(MATCH + "/score").body();
            commentary = beforeRestart.api().get(MATCH + "/commentary").body();
            assertThat(score).contains("\"runs\":10", "\"status\":\"live\"");
        }

        try (RunningAggregator afterRestart = RunningAggregator.start(database, providerB.baseUrl())) {
            // Byte-identical responses from the new instance, before it has ingested anything.
            assertThat(afterRestart.api().get("/matches").body()).isEqualTo(matchList);
            assertThat(afterRestart.api().get(MATCH).body()).isEqualTo(match);
            assertThat(afterRestart.api().get(MATCH + "/score").body()).isEqualTo(score);
            assertThat(afterRestart.api().get(MATCH + "/commentary").body()).isEqualTo(commentary);

            // Provider B's stored state is back as well, although Provider A is the one served.
            ApiResponse providers = afterRestart.api().get(MATCH + "/providers");
            assertThat(providers.<Integer>read("$.providers[0].snapshot.runs")).isEqualTo(10);
            assertThat(providers.<Integer>read("$.providers[0].commentaryCount")).isEqualTo(3);
            assertThat(providers.<Integer>read("$.providers[1].snapshot.sequence")).isEqualTo(15);
            assertThat(providers.<Integer>read("$.providers[1].snapshot.runs")).isEqualTo(9);
            assertThat(providers.<Integer>read("$.providers[1].commentaryCount")).isEqualTo(2);
        }
    }

    @Test
    void theDuplicateSnapshotAndRevisionRulesStillHoldAgainstStateStoredBeforeTheRestart() {
        try (RunningAggregator beforeRestart = RunningAggregator.start(database, providerB.baseUrl())) {
            ingestBeforeRestart(beforeRestart);
        }

        try (RunningAggregator afterRestart = RunningAggregator.start(database, providerB.baseUrl())) {
            // A delivery acknowledged before the restart is still recognised as a duplicate.
            ApiResponse retry = afterRestart.push(
                    delivery("d4").snapshot(4, 1, "live", 1, 10, 1, "1.1").ball("b4", 4, 1, 1, 1, 1, "two runs"));
            assertThat(retry.<String>read("$.result")).isEqualTo("duplicate");

            // An older snapshot still loses to the stored (4, 1); its late ball is still stored.
            ApiResponse late = afterRestart.push(
                    delivery("d3").snapshot(3, 1, "live", 1, 8, 1, "1.0").ball("b3", 3, 1, 1, 0, 6, "four more"));
            assertThat(late.<String>read("$.snapshot")).isEqualTo("ignored");
            assertThat(late.<String>read("$.commentary")).isEqualTo("applied");

            // A lower revision still loses to the correction stored before the restart.
            ApiResponse oldRevision = afterRestart.push(delivery("d2-late").ball("b2", 2, 1, 1, 0, 5, "out"));
            assertThat(oldRevision.<String>read("$.commentary")).isEqualTo("ignored");

            ApiResponse score = afterRestart.api().get(MATCH + "/score");
            assertThat(score.<Integer>read("$.runs")).isEqualTo(10);
            assertThat(score.<Integer>read("$.sequence")).isEqualTo(4);
            ApiResponse commentary = afterRestart.api().get(MATCH + "/commentary");
            assertThat(commentary.<List<String>>read("$.items[*].ballId")).containsExactly("b1", "b2", "b3", "b4");
            assertThat(commentary.<String>read("$.items[1].text")).isEqualTo("out, review stays out");

            // A stale poll still loses to Provider B's snapshot stored before the restart.
            providerB.score(14, 1, "live", 1, 5, 0, "0.5", "2026-10-22T15:00:00.000Z");
            afterRestart.pollProviderB();
            ApiResponse providers = afterRestart.api().get(MATCH + "/providers");
            assertThat(providers.<Integer>read("$.providers[1].snapshot.sequence")).isEqualTo(15);
            assertThat(providers.<Integer>read("$.providers[1].commentaryCount")).isEqualTo(2);

            // And ingestion simply continues: a genuinely newer snapshot is applied.
            ApiResponse next = afterRestart.push(delivery("d5").snapshot(5, 1, "live", 1, 14, 1, "1.2"));
            assertThat(next.<String>read("$.snapshot")).isEqualTo("applied");
            assertThat(afterRestart.api().get(MATCH + "/score").<Integer>read("$.runs")).isEqualTo(14);
        }
    }

    /** Provider A: d1, d2, d4 and a correction of b2. Provider B: one poll with a score and two balls. */
    private static void ingestBeforeRestart(RunningAggregator aggregator) {
        aggregator.push(delivery("d1").snapshot(1, 1, "live", 1, 4, 0, "0.4").ball("b1", 1, 1, 1, 0, 4, "four"));
        aggregator.push(delivery("d2").snapshot(2, 1, "live", 1, 4, 1, "0.5").ball("b2", 2, 1, 1, 0, 5, "out"));
        aggregator.push(delivery("d4").snapshot(4, 1, "live", 1, 10, 1, "1.1").ball("b4", 4, 1, 1, 1, 1, "two runs"));
        aggregator.push(delivery("d2-fix").ball("b2", 2, 2, 1, 0, 5, "out, review stays out"));

        providerB.score(15, 1, "live", 1, 9, 1, "1.0");
        providerB.commentary(
                ball("inn1-0.4", 40, 1, 1, 0, 4, "Four through the covers."),
                ball("inn1-0.5", 50, 1, 1, 0, 5, "Bowled."));
        aggregator.pollProviderB();
    }
}
