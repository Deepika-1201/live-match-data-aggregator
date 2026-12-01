package com.livematch.mock.providerb.timeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import com.livematch.mock.providerb.scenario.Scenario;
import com.livematch.mock.providerb.scenario.Scenario.BallSpec;
import com.livematch.mock.providerb.scenario.Scenario.FrameSpec;
import com.livematch.mock.providerb.scenario.Scenario.FrameType;
import com.livematch.mock.providerb.scenario.Scenario.SnapshotSpec;
import com.livematch.mock.providerb.timeline.ProviderResponses.CommentaryResponse;
import com.livematch.mock.providerb.timeline.ProviderResponses.ScoreResponse;
import org.junit.jupiter.api.Test;

/** How a scenario is turned into frames, and which scenarios are rejected as contradictory. */
class TimelineTest {

    @Test
    void theSameScenarioAlwaysProducesTheSameFrames() {
        Scenario scenario = scenario(
                publish(snapshot(1, 1, 0), ball("b1", 10, 1)),
                hold(),
                publish(snapshot(2, 1, 4), ball("b2", 20, 1)),
                stale(2),
                error(503));

        assertThat(Timeline.from(scenario).frames()).isEqualTo(Timeline.from(scenario).frames());
    }

    @Test
    void timestampsComeFromTheScenarioClockNotFromTheWallClock() {
        Timeline timeline = Timeline.from(scenario(
                publish(snapshot(1, 1, 0)),
                publish(snapshot(2, 1, 4), ball("b1", 10, 1))));

        assertThat(scoreOf(timeline, 0).snapshot().asOf()).isEqualTo("2026-10-22T14:00:00.000Z");
        assertThat(scoreOf(timeline, 1).snapshot().asOf()).isEqualTo("2026-10-22T14:00:30.000Z");
        assertThat(commentaryOf(timeline, 1).items().get(0).occurredAt()).isEqualTo("2026-10-22T14:00:30.000Z");
    }

    @Test
    void aHoldAfterAnErrorServesTheLastGoodAnswersAgain() {
        Timeline timeline = Timeline.from(scenario(
                publish(snapshot(1, 1, 0), ball("b1", 10, 1)),
                error(503),
                hold()));

        assertThat(timeline.frame(1).score().status()).isEqualTo(503);
        assertThat(timeline.frame(2).score()).isEqualTo(timeline.frame(0).score());
        assertThat(timeline.frame(2).commentary()).isEqualTo(timeline.frame(0).commentary());
    }

    @Test
    void aPublishWithoutASnapshotKeepsTheCurrentScore() {
        Timeline timeline = Timeline.from(scenario(
                publish(snapshot(1, 1, 0)),
                publish(null, ball("b1", 10, 1))));

        assertThat(scoreOf(timeline, 1)).isEqualTo(scoreOf(timeline, 0));
        assertThat(commentaryOf(timeline, 1).items()).hasSize(1);
    }

    @Test
    void commentaryIsServedInSequenceOrderWhateverOrderItWasPublishedIn() {
        Timeline timeline = Timeline.from(scenario(
                publish(snapshot(1, 1, 0), ball("b3", 30, 1), ball("b1", 10, 1)),
                publish(null, ball("b2", 20, 1))));

        assertThat(commentaryOf(timeline, 1).items())
                .extracting(ProviderResponses.Item::ballId)
                .containsExactly("b1", "b2", "b3");
    }

    @Test
    void anErrorFrameDefaultsTo503() {
        Timeline timeline = Timeline.from(scenario(publish(snapshot(1, 1, 0)), error(null)));

        assertThat(timeline.frame(1).score().status()).isEqualTo(503);
        assertThat(timeline.frame(1).commentary().status()).isEqualTo(503);
    }

    // ---- scenarios that contradict themselves are rejected when the mock starts ----

    @Test
    void theFirstFrameMustPublishASnapshot() {
        assertThatThrownBy(() -> Timeline.from(scenario(hold())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("first frame must publish a snapshot");
        assertThatThrownBy(() -> Timeline.from(scenario(publish(null, ball("b1", 10, 1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("first frame must publish a snapshot");
    }

    @Test
    void aPublishedSnapshotMustBeNewerThanTheCurrentOne() {
        assertThatThrownBy(() -> Timeline.from(scenario(
                publish(snapshot(2, 1, 4)),
                publish(snapshot(2, 1, 6)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not newer than");
        assertThatThrownBy(() -> Timeline.from(scenario(
                publish(snapshot(2, 1, 4)),
                publish(snapshot(1, 5, 6)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not newer than");
    }

    @Test
    void republishingABallNeedsAHigherRevision() {
        assertThatThrownBy(() -> Timeline.from(scenario(
                publish(snapshot(1, 1, 0), ball("b1", 10, 1)),
                publish(null, ball("b1", 10, 1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a correction needs a higher revision");
    }

    @Test
    void aStaleFrameMustPointAtAnOlderSnapshot() {
        // Frame 1 is a hold: one frame back holds the very same snapshot, so it is not stale.
        assertThatThrownBy(() -> Timeline.from(scenario(
                publish(snapshot(1, 1, 0)),
                hold(),
                stale(1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("which is not older");
    }

    @Test
    void aStaleFrameMustPointAtAnExistingGoodFrame() {
        assertThatThrownBy(() -> Timeline.from(scenario(publish(snapshot(1, 1, 0)), stale(5))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("framesBack must be between 1 and 1");
        assertThatThrownBy(() -> Timeline.from(scenario(
                publish(snapshot(1, 1, 0)),
                error(503),
                publish(snapshot(2, 1, 4)),
                stale(2))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must point at a publish or hold frame");
    }

    @Test
    void anErrorStatusMustBeAnHttpErrorStatus() {
        assertThatThrownBy(() -> Timeline.from(scenario(publish(snapshot(1, 1, 0)), error(200))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("status must be an HTTP error status");
    }

    private static ScoreResponse scoreOf(Timeline timeline, int frame) {
        return (ScoreResponse) timeline.frame(frame).score().body();
    }

    private static CommentaryResponse commentaryOf(Timeline timeline, int frame) {
        return (CommentaryResponse) timeline.frame(frame).commentary().body();
    }

    private static Scenario scenario(FrameSpec... frames) {
        return new Scenario("test", null, "b-match-1001", Instant.parse("2026-10-22T14:00:00Z"), 30, List.of(frames));
    }

    private static FrameSpec publish(SnapshotSpec snapshot, BallSpec... balls) {
        return new FrameSpec("publish", FrameType.PUBLISH, snapshot, List.of(balls), null, null);
    }

    private static FrameSpec hold() {
        return new FrameSpec("hold", FrameType.HOLD, null, null, null, null);
    }

    private static FrameSpec stale(int framesBack) {
        return new FrameSpec("stale", FrameType.STALE, null, null, framesBack, null);
    }

    private static FrameSpec error(Integer status) {
        return new FrameSpec("error", FrameType.ERROR, null, null, null, status);
    }

    private static SnapshotSpec snapshot(long sequence, int revision, int runs) {
        return new SnapshotSpec(sequence, revision, "live", 1, runs, 0, "0.0");
    }

    private static BallSpec ball(String ballId, long sequence, int revision) {
        return new BallSpec(ballId, sequence, revision, 1, 0, 1, "text of " + ballId);
    }
}
