package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

/**
 * The "Worked push example" table from the assignment, replayed row by row. After every
 * arrival the test checks the "Score afterwards" and "Commentary afterwards" columns.
 */
class WorkedExampleTest extends IntegrationTestBase {

    @Test
    void theSixStepsOfTheWorkedExampleProduceTheStatedScoreAndCommentary() {
        // Step 1: d1, snapshot (1, 1) = 4/0 in 0.4, ball b1 rev 1, text "four"
        push(delivery("d1").snapshot(1, 1, "live", 1, 4, 0, "0.4").ball("b1", 1, 1, 1, 0, 4, "four"));
        assertThat(clientScore()).isEqualTo("4/0 in 0.4");
        assertThat(clientBallIds()).containsExactly("b1");

        // Step 2: d2, snapshot (2, 1) = 4/1 in 0.5, ball b2 rev 1, text "out"
        push(delivery("d2").snapshot(2, 1, "live", 1, 4, 1, "0.5").ball("b2", 2, 1, 1, 0, 5, "out"));
        assertThat(clientScore()).isEqualTo("4/1 in 0.5");
        assertThat(clientBallIds()).containsExactly("b1", "b2");

        // Step 3: d2 again -> score 4/1, commentary unchanged
        String commentaryBeforeRetry = getCommentary().body();
        ApiResponse retry =
                push(delivery("d2").snapshot(2, 1, "live", 1, 4, 1, "0.5").ball("b2", 2, 1, 1, 0, 5, "out"));
        assertThat(retry.<String>read("$.result")).isEqualTo("duplicate");
        assertThat(clientScore()).isEqualTo("4/1 in 0.5");
        assertThat(getCommentary().body()).isEqualTo(commentaryBeforeRetry);

        // Step 4: d4, snapshot (4, 1) = 10/1 in 1.1, ball b4 -> commentary b1, b2, b4
        push(delivery("d4").snapshot(4, 1, "live", 1, 10, 1, "1.1").ball("b4", 4, 1, 1, 1, 1, "two runs"));
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b4");

        // Step 5: d3, snapshot (3, 1) = 8/1 in 1.0, ball b3 -> score stays 10/1, commentary b1, b2, b3, b4
        ApiResponse late =
                push(delivery("d3").snapshot(3, 1, "live", 1, 8, 1, "1.0").ball("b3", 3, 1, 1, 0, 6, "four more"));
        assertThat(late.<String>read("$.snapshot")).isEqualTo("ignored");
        assertThat(late.<String>read("$.commentary")).isEqualTo("applied");
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b3", "b4");

        // Step 6: d5, snapshot (4, 1) repeated, ball b2 rev 2, text "out, review stays out"
        //         -> score stays 10/1, one b2, text replaced
        ApiResponse correction = push(delivery("d5")
                .snapshot(4, 1, "live", 1, 10, 1, "1.1")
                .ball("b2", 2, 2, 1, 0, 5, "out, review stays out"));
        assertThat(correction.<String>read("$.snapshot")).isEqualTo("ignored");
        assertThat(correction.<String>read("$.commentary")).isEqualTo("applied");
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b3", "b4");
        assertThat(clientCommentaryTexts()).containsExactly("four", "out, review stays out", "four more", "two runs");
        List<Integer> revisions = getCommentary().read("$.items[*].revision");
        assertThat(revisions).containsExactly(1, 2, 1, 1);

        // "A genuine score correction is a higher snapshot revision, such as (4, 2), and that
        // snapshot must be applied."
        ApiResponse scoreCorrection = push(delivery("d6").snapshot(4, 2, "live", 1, 11, 1, "1.1"));
        assertThat(scoreCorrection.<String>read("$.snapshot")).isEqualTo("applied");
        assertThat(clientScore()).isEqualTo("11/1 in 1.1");
    }
}
