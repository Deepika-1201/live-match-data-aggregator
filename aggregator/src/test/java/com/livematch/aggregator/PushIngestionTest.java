package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import com.livematch.aggregator.support.PushEvent;
import org.junit.jupiter.api.Test;

/**
 * The push path, driven through the real webhook and observed through the real read API.
 *
 * <p>Covers the assignment's cases: ordered ingestion, duplicate push delivery, an older
 * snapshot arriving after a newer one with the late ball still returned in sequence order, and
 * a commentary correction.
 */
class PushIngestionTest extends IntegrationTestBase {

    // ---- ordered ingestion ----

    @Test
    void orderedDeliveriesAdvanceTheScoreAndAppendCommentary() {
        ApiResponse first = push(d1());
        ApiResponse second = push(d2());

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.<String>read("$.deliveryId")).isEqualTo("d1");
        assertThat(first.<String>read("$.result")).isEqualTo("processed");
        assertThat(first.<String>read("$.matchId")).isEqualTo(MATCH_ID);
        assertThat(first.<String>read("$.snapshot")).isEqualTo("applied");
        assertThat(first.<String>read("$.commentary")).isEqualTo("applied");
        assertThat(second.status()).isEqualTo(200);

        assertThat(clientScore()).isEqualTo("4/1 in 0.5");
        assertThat(clientBallIds()).containsExactly("b1", "b2");
        assertThat(clientCommentaryTexts()).containsExactly("four", "out");
    }

    // ---- duplicate push delivery ----

    @Test
    void aRepeatedDeliveryIdLeavesStoredStateUnchanged() {
        push(d1());
        push(d2());
        String scoreBefore = getScore().body();
        String commentaryBefore = getCommentary().body();

        ApiResponse retry = push(d2());

        assertThat(retry.status()).isEqualTo(200);
        assertThat(retry.<String>read("$.result")).isEqualTo("duplicate");
        // Byte-identical responses: not even the updatedAt timestamps moved.
        assertThat(getScore().body()).isEqualTo(scoreBefore);
        assertThat(getCommentary().body()).isEqualTo(commentaryBefore);
        assertThat(clientBallIds()).containsExactly("b1", "b2");
        assertThat(rowCount("push_deliveries")).isEqualTo(2);
        assertThat(rowCount("commentary_items")).isEqualTo(2);
    }

    @Test
    void aRepeatedDeliveryIdIsSkippedEvenWhenItsBodyIsDifferent() {
        push(d1());

        // deliveryId identifies the message. Whatever arrives under a known id is a retry.
        ApiResponse retry = push(delivery("d1")
                .snapshot(9, 1, "completed", 2, 199, 9, "19.5")
                .ball("b9", 9, 1, 2, 19, 5, "not the same body"));

        assertThat(retry.<String>read("$.result")).isEqualTo("duplicate");
        assertThat(clientScore()).isEqualTo("4/0 in 0.4");
        assertThat(clientBallIds()).containsExactly("b1");
    }

    // ---- an older snapshot arriving after a newer one; the late ball is still served in order ----

    @Test
    void anOlderSnapshotArrivingLateKeepsTheNewerScoreAndStillStoresItsBall() {
        push(d1());
        push(d2());
        push(d4());
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b4");

        ApiResponse late = push(d3());

        assertThat(late.status()).isEqualTo(200);
        assertThat(late.<String>read("$.snapshot")).isEqualTo("ignored");
        assertThat(late.<String>read("$.commentary")).isEqualTo("applied");
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        assertThat(clientBallIds()).containsExactly("b1", "b2", "b3", "b4");
    }

    @Test
    void theNewerScoreIsServedImmediatelyWithoutWaitingForTheMissingBall() {
        push(d1());
        push(d2());

        push(d4());

        // Sequence 3 has not arrived. The score is not held back for it.
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
        List<Integer> sequences = getCommentary().read("$.items[*].sequence");
        assertThat(sequences).containsExactly(1, 2, 4);
    }

    // ---- a commentary correction ----

    @Test
    void aCommentaryCorrectionReplacesTheTextAndKeepsOneEntryPerBall() {
        push(d1());
        push(d2());

        // A correction: new deliveryId, same ballId, higher revision. It carries no snapshot.
        ApiResponse correction = push(delivery("d5").ball("b2", 2, 2, 1, 0, 5, "out, review stays out"));

        assertThat(correction.<String>read("$.snapshot")).isEqualTo("absent");
        assertThat(correction.<String>read("$.commentary")).isEqualTo("applied");
        assertThat(clientBallIds()).containsExactly("b1", "b2");
        assertThat(clientCommentaryTexts()).containsExactly("four", "out, review stays out");
        List<Integer> revisions = getCommentary().read("$.items[*].revision");
        assertThat(revisions).containsExactly(1, 2);
        assertThat(clientScore()).isEqualTo("4/1 in 0.5");
    }

    @Test
    void aCorrectionWithAnEqualOrLowerRevisionLeavesTheTextAsItIs() {
        push(d1());
        push(delivery("d-rev3").ball("b1", 1, 3, 1, 0, 4, "third wording"));

        ApiResponse equal = push(delivery("d-rev3-again").ball("b1", 1, 3, 1, 0, 4, "another third wording"));
        ApiResponse lower = push(delivery("d-rev2-late").ball("b1", 1, 2, 1, 0, 4, "second wording, arriving late"));

        assertThat(equal.<String>read("$.commentary")).isEqualTo("ignored");
        assertThat(lower.<String>read("$.commentary")).isEqualTo("ignored");
        assertThat(clientCommentaryTexts()).containsExactly("third wording");
    }

    // ---- the snapshot rule through the API ----

    @Test
    void aRepeatedSnapshotVersionUnderANewDeliveryIdIsNotApplied() {
        push(d4());

        // Same (4, 1), different content. Not strictly newer, so it does not apply.
        ApiResponse repeat = push(delivery("d4-other").snapshot(4, 1, "live", 1, 99, 9, "9.9"));

        assertThat(repeat.<String>read("$.result")).isEqualTo("processed");
        assertThat(repeat.<String>read("$.snapshot")).isEqualTo("ignored");
        assertThat(clientScore()).isEqualTo("10/1 in 1.1");
    }

    @Test
    void aScoreCorrectionIsAHigherRevisionOfTheSameSequenceAndIsApplied() {
        push(d4());

        ApiResponse correction = push(delivery("d4-fix").snapshot(4, 2, "live", 1, 12, 1, "1.1"));

        assertThat(correction.<String>read("$.snapshot")).isEqualTo("applied");
        assertThat(clientScore()).isEqualTo("12/1 in 1.1");
        assertThat(getScore().<Integer>read("$.sequence")).isEqualTo(4);
        assertThat(getScore().<Integer>read("$.revision")).isEqualTo(2);

        // The original revision arriving again afterwards must not undo the correction.
        push(delivery("d4-late").snapshot(4, 1, "live", 1, 10, 1, "1.1"));
        assertThat(clientScore()).isEqualTo("12/1 in 1.1");
    }

    @Test
    void sequenceIsComparedBeforeRevision() {
        push(delivery("a").snapshot(4, 9, "live", 1, 40, 0, "4.0"));

        // (5, 1) is newer than (4, 9).
        push(delivery("b").snapshot(5, 1, "live", 1, 50, 0, "5.0"));
        assertThat(clientScore()).isEqualTo("50/0 in 5.0");

        // (4, 10) is still older than (5, 1), however high the revision.
        push(delivery("c").snapshot(4, 10, "live", 1, 41, 0, "4.0"));
        assertThat(clientScore()).isEqualTo("50/0 in 5.0");
    }

    @Test
    void occurredAtDoesNotDecideWhichSnapshotWins() {
        push(delivery("newer").occurredAt("2026-10-22T14:00:00.000Z").snapshot(5, 1, "live", 1, 50, 0, "5.0"));

        // An older version stamped with a much later event time still loses.
        ApiResponse older = push(delivery("older")
                .occurredAt("2026-10-22T18:00:00.000Z")
                .snapshot(4, 1, "live", 1, 40, 0, "4.0"));

        assertThat(older.<String>read("$.snapshot")).isEqualTo("ignored");
        assertThat(clientScore()).isEqualTo("50/0 in 5.0");
        assertThat(getScore().<String>read("$.providerTime")).isEqualTo("2026-10-22T14:00:00Z");
    }

    @Test
    void aStrictlyNewerSnapshotIsAppliedAsItIsEvenWhenTheStatusGoesBackwards() {
        push(delivery("over").snapshot(1, 1, "completed", 2, 150, 8, "20.0"));

        // The provider reopens the match. Its newer snapshot is the truth; transitions are not policed.
        ApiResponse reopened = push(delivery("reopened").snapshot(2, 1, "live", 2, 150, 8, "19.5"));

        assertThat(reopened.<String>read("$.snapshot")).isEqualTo("applied");
        assertThat(getScore().<String>read("$.status")).isEqualTo("live");
        assertThat(clientScore()).isEqualTo("150/8 in 19.5");
    }

    // ---- events that carry only one part ----

    @Test
    void aStatusChangeMaySendOnlyASnapshot() {
        push(d1());

        ApiResponse statusChange = push(delivery("d-break").snapshot(2, 1, "innings_break", 1, 4, 0, "0.4"));

        assertThat(statusChange.<String>read("$.snapshot")).isEqualTo("applied");
        assertThat(statusChange.<String>read("$.commentary")).isEqualTo("absent");
        assertThat(getScore().<String>read("$.status")).isEqualTo("innings_break");
        assertThat(clientBallIds()).containsExactly("b1");
    }

    @Test
    void commentaryCanArriveBeforeAnySnapshot() {
        push(delivery("only-ball").ball("b1", 1, 1, 1, 0, 4, "four"));

        assertThat(clientBallIds()).containsExactly("b1");
        assertThat(getScore().<String>read("$.status")).isEqualTo("scheduled");
        assertThat(getScore().<Object>read("$.runs")).isNull();
    }

    @Test
    void everyStatusValueIsAccepted() {
        long sequence = 1;
        for (String status : List.of("scheduled", "live", "innings_break", "completed", "abandoned")) {
            ApiResponse response = push(delivery("status-" + status).snapshot(sequence++, 1, status, 1, 0, 0, "0.0"));

            assertThat(response.status()).isEqualTo(200);
            assertThat(getScore().<String>read("$.status")).isEqualTo(status);
        }
    }

    // ---- the deliveries of the assignment's worked example ----

    private static PushEvent d1() {
        return delivery("d1").snapshot(1, 1, "live", 1, 4, 0, "0.4").ball("b1", 1, 1, 1, 0, 4, "four");
    }

    private static PushEvent d2() {
        return delivery("d2").snapshot(2, 1, "live", 1, 4, 1, "0.5").ball("b2", 2, 1, 1, 0, 5, "out");
    }

    private static PushEvent d3() {
        return delivery("d3").snapshot(3, 1, "live", 1, 8, 1, "1.0").ball("b3", 3, 1, 1, 0, 6, "four more");
    }

    private static PushEvent d4() {
        return delivery("d4").snapshot(4, 1, "live", 1, 10, 1, "1.1").ball("b4", 4, 1, 1, 1, 1, "two runs");
    }
}
