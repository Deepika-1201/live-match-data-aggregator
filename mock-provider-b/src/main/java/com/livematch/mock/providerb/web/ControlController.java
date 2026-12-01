package com.livematch.mock.providerb.web;

import java.util.Locale;

import com.livematch.mock.providerb.MockProviderBProperties;
import com.livematch.mock.providerb.timeline.Frame;
import com.livematch.mock.providerb.timeline.FrameCursor;
import com.livematch.mock.providerb.timeline.ProviderResponses.ErrorBody;
import com.livematch.mock.providerb.timeline.Timeline;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets a person or a test drive the mock: see which frame is being served, step to the next
 * one, or jump to any frame. Not part of the provider contract.
 */
@RestController
@RequestMapping("/control")
public class ControlController {

    /**
     * @param frame     index of the frame being served, starting at 0
     * @param lastFrame index of the final frame
     * @param type      {@code publish}, {@code hold}, {@code stale} or {@code error}
     */
    public record State(String scenario, String mode, int frame, int lastFrame, String type, String label) {
    }

    private final Timeline timeline;
    private final FrameCursor cursor;
    private final MockProviderBProperties properties;

    public ControlController(Timeline timeline, FrameCursor cursor, MockProviderBProperties properties) {
        this.timeline = timeline;
        this.cursor = cursor;
        this.properties = properties;
    }

    @GetMapping("/state")
    public State state() {
        return stateOf(cursor.current());
    }

    /** Moves to the next frame. On the last frame it stays where it is. */
    @PostMapping("/advance")
    public State advance() {
        return stateOf(cursor.advance());
    }

    /** Jumps to a frame. Jumping backwards makes the mock serve older data again. */
    @PostMapping("/frame/{index}")
    public State goTo(@PathVariable int index) {
        return stateOf(cursor.goTo(index));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorBody> handleBadFrameIndex(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ErrorBody(exception.getMessage()));
    }

    private State stateOf(Frame frame) {
        return new State(
                timeline.scenarioName(),
                properties.mode().name().toLowerCase(Locale.ROOT),
                frame.index(),
                timeline.lastIndex(),
                frame.type().name().toLowerCase(Locale.ROOT),
                frame.label());
    }
}
