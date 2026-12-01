package com.livematch.mock.providerb;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import com.livematch.mock.providerb.MockProviderBProperties.Mode;
import com.livematch.mock.providerb.timeline.Frame;
import com.livematch.mock.providerb.timeline.FrameCursor;
import com.livematch.mock.providerb.timeline.Timeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * In {@code auto} mode, moves the match one frame forward every step interval, so that the
 * match evolves on its own while it is being polled. In {@code manual} mode it does nothing.
 */
@Component
public class AutoAdvancer {

    private static final Logger log = LoggerFactory.getLogger(AutoAdvancer.class);

    private final TaskScheduler scheduler;
    private final FrameCursor cursor;
    private final Timeline timeline;
    private final MockProviderBProperties properties;

    public AutoAdvancer(TaskScheduler scheduler, FrameCursor cursor, Timeline timeline, MockProviderBProperties properties) {
        this.scheduler = scheduler;
        this.cursor = cursor;
        this.timeline = timeline;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        log.info("Scenario '{}' loaded: {} frames for match {}",
                timeline.scenarioName(), timeline.frames().size(), timeline.providerMatchId());
        logFrame(cursor.current());

        if (properties.mode() == Mode.MANUAL) {
            log.info("Manual mode: POST /control/advance moves to the next frame");
            return;
        }
        Duration interval = properties.stepInterval();
        scheduler.scheduleAtFixedRate(this::advance, Instant.now().plus(interval), interval);
        log.info("Auto mode: moving to the next frame every {} ms", interval.toMillis());
    }

    private void advance() {
        if (cursor.atLastFrame()) {
            return;
        }
        logFrame(cursor.advance());
    }

    private void logFrame(Frame frame) {
        log.info("frame {}/{} [{}] {}",
                frame.index(), timeline.lastIndex(), frame.type().name().toLowerCase(Locale.ROOT), frame.label());
    }
}
