package com.livematch.mock.providerb.timeline;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.livematch.mock.providerb.scenario.Scenario;
import com.livematch.mock.providerb.scenario.Scenario.BallSpec;
import com.livematch.mock.providerb.scenario.Scenario.FrameSpec;
import com.livematch.mock.providerb.scenario.Scenario.FrameType;
import com.livematch.mock.providerb.scenario.Scenario.SnapshotSpec;
import com.livematch.mock.providerb.timeline.Frame.Reply;
import com.livematch.mock.providerb.timeline.ProviderResponses.CommentaryResponse;
import com.livematch.mock.providerb.timeline.ProviderResponses.ErrorBody;
import com.livematch.mock.providerb.timeline.ProviderResponses.Item;
import com.livematch.mock.providerb.timeline.ProviderResponses.ScoreResponse;
import com.livematch.mock.providerb.timeline.ProviderResponses.Snapshot;

/**
 * Every response the mock will ever give, computed once from the scenario when the
 * application starts. Serving a request is then a lookup of the current frame, which is what
 * makes the mock deterministic: the same scenario always yields the same frames.
 */
public final class Timeline {

    /** Millisecond precision with a literal Z, the format used in the assignment's examples. */
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final int DEFAULT_ERROR_STATUS = 503;

    private final String scenarioName;
    private final String providerMatchId;
    private final List<Frame> frames;

    private Timeline(String scenarioName, String providerMatchId, List<Frame> frames) {
        this.scenarioName = scenarioName;
        this.providerMatchId = providerMatchId;
        this.frames = List.copyOf(frames);
    }

    /**
     * Plays the scenario forward once and records what each endpoint answers in every frame.
     *
     * @throws IllegalArgumentException when the scenario contradicts itself, for example a
     *                                  {@code stale} frame that is not actually older
     */
    public static Timeline from(Scenario scenario) {
        String matchId = scenario.providerMatchId();
        List<Frame> frames = new ArrayList<>();

        // The provider's true state as the scenario unfolds.
        Snapshot currentSnapshot = null;
        Map<String, Item> ballsById = new LinkedHashMap<>();
        // The last good answers, which a "hold" frame repeats byte for byte.
        Reply currentScore = null;
        Reply currentCommentary = null;

        for (int index = 0; index < scenario.frames().size(); index++) {
            FrameSpec spec = scenario.frames().get(index);
            String frameTime = TIMESTAMP.format(scenario.startsAt().plusSeconds((long) index * scenario.secondsPerFrame()));
            String where = "Scenario '%s', frame %d ('%s'): ".formatted(scenario.name(), index, spec.label());

            if (index == 0 && (spec.type() != FrameType.PUBLISH || spec.snapshot() == null)) {
                throw new IllegalArgumentException(where + "the first frame must publish a snapshot");
            }

            Reply score;
            Reply commentary;
            switch (spec.type()) {
                case PUBLISH -> {
                    if (spec.snapshot() != null) {
                        requireNewer(where, currentSnapshot, spec.snapshot());
                        currentSnapshot = toSnapshot(spec.snapshot(), frameTime);
                    }
                    for (BallSpec ball : spec.commentary() == null ? List.<BallSpec>of() : spec.commentary()) {
                        Item known = ballsById.get(ball.ballId());
                        if (known != null && ball.revision() <= known.revision()) {
                            throw new IllegalArgumentException(where + "ball '%s' is already published at revision %d;"
                                    .formatted(ball.ballId(), known.revision()) + " a correction needs a higher revision");
                        }
                        // A correction keeps the time the ball was bowled.
                        String occurredAt = known != null ? known.occurredAt() : frameTime;
                        ballsById.put(ball.ballId(), toItem(ball, occurredAt));
                    }
                    currentScore = Reply.ok(new ScoreResponse(ProviderResponses.PROVIDER, matchId, currentSnapshot));
                    currentCommentary = Reply.ok(new CommentaryResponse(
                            ProviderResponses.PROVIDER, matchId, inSequenceOrder(ballsById)));
                    score = currentScore;
                    commentary = currentCommentary;
                }
                case HOLD -> {
                    score = currentScore;
                    commentary = currentCommentary;
                }
                case STALE -> {
                    Frame source = staleSource(where, frames, index, spec.framesBack());
                    Snapshot old = ((ScoreResponse) source.score().body()).snapshot();
                    if (!isNewer(currentSnapshot, old.sequence(), old.revision())) {
                        throw new IllegalArgumentException(where + "frame %d holds snapshot (%d, %d), which is not older"
                                .formatted(source.index(), old.sequence(), old.revision()) + " than the current one");
                    }
                    // The old tuple and the old scoreboard, under a fresh timestamp.
                    score = Reply.ok(new ScoreResponse(ProviderResponses.PROVIDER, matchId, old.withAsOf(frameTime)));
                    commentary = source.commentary();
                }
                case ERROR -> {
                    int status = spec.status() == null ? DEFAULT_ERROR_STATUS : spec.status();
                    if (status < 400 || status > 599) {
                        throw new IllegalArgumentException(where + "status must be an HTTP error status, was " + status);
                    }
                    score = new Reply(status, new ErrorBody("temporarily unavailable"));
                    commentary = score;
                }
                default -> throw new IllegalStateException("Unhandled frame type " + spec.type());
            }
            frames.add(new Frame(index, spec.label(), spec.type(), score, commentary));
        }
        return new Timeline(scenario.name(), matchId, frames);
    }

    public String scenarioName() {
        return scenarioName;
    }

    public String providerMatchId() {
        return providerMatchId;
    }

    public List<Frame> frames() {
        return frames;
    }

    public Frame frame(int index) {
        return frames.get(index);
    }

    public int lastIndex() {
        return frames.size() - 1;
    }

    private static Frame staleSource(String where, List<Frame> frames, int index, Integer framesBack) {
        if (framesBack == null || framesBack < 1 || framesBack > index) {
            throw new IllegalArgumentException(where + "framesBack must be between 1 and " + index);
        }
        Frame source = frames.get(index - framesBack);
        if (source.type() != FrameType.PUBLISH && source.type() != FrameType.HOLD) {
            throw new IllegalArgumentException(where + "framesBack must point at a publish or hold frame, frame %d is %s"
                    .formatted(source.index(), source.type()));
        }
        return source;
    }

    /** The provider's own truth only moves forward; serving something old is what "stale" is for. */
    private static void requireNewer(String where, Snapshot current, SnapshotSpec next) {
        if (current != null && !isNewer(next, current.sequence(), current.revision())) {
            throw new IllegalArgumentException(where + "snapshot (%d, %d) is not newer than (%d, %d);"
                    .formatted(next.sequence(), next.revision(), current.sequence(), current.revision())
                    + " use a stale frame to serve an old snapshot");
        }
    }

    private static boolean isNewer(SnapshotSpec candidate, long sequence, int revision) {
        return candidate.sequence() > sequence || (candidate.sequence() == sequence && candidate.revision() > revision);
    }

    private static boolean isNewer(Snapshot candidate, long sequence, int revision) {
        return candidate.sequence() > sequence || (candidate.sequence() == sequence && candidate.revision() > revision);
    }

    private static Snapshot toSnapshot(SnapshotSpec spec, String asOf) {
        return new Snapshot(
                spec.sequence(), spec.revision(), spec.status(), spec.innings(), spec.runs(), spec.wickets(), spec.overs(), asOf);
    }

    private static Item toItem(BallSpec spec, String occurredAt) {
        return new Item(
                spec.ballId(), spec.sequence(), spec.revision(), spec.innings(), spec.over(), spec.ball(), spec.text(), occurredAt);
    }

    private static List<Item> inSequenceOrder(Map<String, Item> ballsById) {
        return ballsById.values().stream()
                .sorted(Comparator.comparingLong(Item::sequence).thenComparing(Item::ballId))
                .toList();
    }
}
