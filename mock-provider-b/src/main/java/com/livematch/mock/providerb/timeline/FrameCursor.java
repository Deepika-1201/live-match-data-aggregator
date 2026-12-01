package com.livematch.mock.providerb.timeline;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Points at the frame currently being served. It only moves when something moves it: the
 * auto-advancer on a timer, or a call to the control endpoints. A {@code GET} never moves it.
 */
public final class FrameCursor {

    private final Timeline timeline;
    private final AtomicInteger index = new AtomicInteger(0);

    public FrameCursor(Timeline timeline) {
        this.timeline = timeline;
    }

    public Frame current() {
        return timeline.frame(index.get());
    }

    /** Moves one frame forward. On the last frame it stays there: the match is over. */
    public Frame advance() {
        return timeline.frame(index.updateAndGet(current -> Math.min(current + 1, timeline.lastIndex())));
    }

    /**
     * Jumps to any frame, forwards or backwards.
     *
     * @throws IllegalArgumentException when there is no frame with that index
     */
    public Frame goTo(int target) {
        if (target < 0 || target > timeline.lastIndex()) {
            throw new IllegalArgumentException("Frame index must be between 0 and " + timeline.lastIndex());
        }
        index.set(target);
        return timeline.frame(target);
    }

    public boolean atLastFrame() {
        return index.get() == timeline.lastIndex();
    }
}
