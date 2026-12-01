package com.livematch.aggregator;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replays the push generator's scenario files through the real webhook.
 *
 * <p>The scenario files are data, not code, so this test reads them straight from the
 * {@code mock-provider-a} module instead of depending on it. It pins down what the aggregator
 * answers to every scripted delivery and the state the read API ends in, which is exactly what
 * a reviewer sees when running the generator against the service.
 */
class ProviderAScenarioReplayTest extends IntegrationTestBase {

    private static final Path SCENARIOS =
            Path.of("..", "mock-provider-a", "src", "main", "resources", "scenarios");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void theWorkedExampleScenarioEndsInTheStateTheAssignmentStates() {
        List<String> answers = replay("worked-example");

        assertThat(answers).containsExactly(
                "processed snapshot=applied commentary=applied",   // d1
                "processed snapshot=applied commentary=applied",   // d2
                "duplicate",                                       // d2 again
                "processed snapshot=applied commentary=applied",   // d4
                "processed snapshot=ignored commentary=applied",   // d3: older snapshot, late ball
                "processed snapshot=ignored commentary=applied");  // d5: (4, 1) repeated, b2 rev 2

        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b3", "b4");
        assertThat(clientCommentaryTexts()).containsExactly("four", "out, review stays out", "four more", "two runs");
    }

    @Test
    void theFullMatchScenarioEndsCompletedWithTenBallsInOrder() {
        List<String> answers = replay("full-match");

        assertThat(answers).containsExactly(
                "processed snapshot=applied commentary=absent",    //  1 scheduled
                "processed snapshot=applied commentary=absent",    //  2 live
                "processed snapshot=applied commentary=applied",   //  3 ball 0.1
                "processed snapshot=applied commentary=applied",   //  4 ball 0.2
                "duplicate",                                       //  5 a-004 again
                "processed snapshot=applied commentary=applied",   //  6 ball 0.4 overtakes ball 0.3
                "processed snapshot=ignored commentary=applied",   //  7 ball 0.3: older snapshot, late ball
                "processed snapshot=applied commentary=applied",   //  8 ball 0.5
                "processed snapshot=applied commentary=applied",   //  9 ball 0.6
                "processed snapshot=absent commentary=applied",    // 10 commentary correction
                "processed snapshot=applied commentary=absent",    // 11 score correction (8, 2)
                "processed snapshot=applied commentary=absent",    // 12 innings break
                "processed snapshot=applied commentary=absent",    // 13 second innings
                "processed snapshot=applied commentary=applied",   // 14
                "processed snapshot=applied commentary=applied",   // 15
                "duplicate",                                       // 16 a-009 again
                "processed snapshot=applied commentary=applied",   // 17
                "processed snapshot=applied commentary=applied",   // 18
                "processed snapshot=applied commentary=absent",    // 19 completed
                "processed snapshot=ignored commentary=ignored");  // 20 out-of-date message

        ApiResponse score = getScore();
        assertThat(score.<String>read("$.status")).isEqualTo("completed");
        assertThat(score.<Integer>read("$.innings")).isEqualTo(2);
        assertThat(score.<Integer>read("$.sequence")).isEqualTo(15);
        assertThat(clientScore()).isEqualTo("12/1 in 0.4");

        assertThat(clientBallIds()).containsExactly(
                "inn1-0.1", "inn1-0.2", "inn1-0.3", "inn1-0.4", "inn1-0.5", "inn1-0.6",
                "inn2-0.1", "inn2-0.2", "inn2-0.3", "inn2-0.4");
        // The corrected ball is served at revision 2 and the late revision 1 did not undo it.
        assertThat(getCommentary().<Integer>read("$.items[5].revision")).isEqualTo(2);
        assertThat(getCommentary().<String>read("$.items[5].text")).contains("Six, not four");
        assertThat(rowCount("push_deliveries")).isEqualTo(18);
    }

    @Test
    void replayingAScenarioASecondTimeChangesNothing() {
        replay("full-match");
        String score = getScore().body();
        String commentary = getCommentary().body();

        List<String> secondRun = replay("full-match");

        assertThat(secondRun).containsOnly("duplicate");
        assertThat(getScore().body()).isEqualTo(score);
        assertThat(getCommentary().body()).isEqualTo(commentary);
    }

    /** Posts every event of the scenario in file order and returns a one-line summary of each answer. */
    private List<String> replay(String scenario) {
        List<Map<String, Object>> events = JsonPath.read(read(scenario), "$.steps[*].event");
        List<String> answers = new ArrayList<>();
        for (Map<String, Object> event : events) {
            ApiResponse response = api.postJson("/webhooks/provider-a", JSON.writeValueAsString(event));
            assertThat(response.status()).isEqualTo(200);
            String result = response.read("$.result");
            answers.add("duplicate".equals(result)
                    ? result
                    : "%s snapshot=%s commentary=%s".formatted(
                            result, response.<String>read("$.snapshot"), response.<String>read("$.commentary")));
        }
        return answers;
    }

    private static String read(String scenario) {
        Path file = SCENARIOS.resolve(scenario + ".json");
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Scenario file not found: " + file.toAbsolutePath(), e);
        }
    }
}
