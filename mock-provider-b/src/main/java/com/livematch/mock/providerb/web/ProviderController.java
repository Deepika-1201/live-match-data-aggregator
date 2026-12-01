package com.livematch.mock.providerb.web;

import java.util.function.Function;

import com.livematch.mock.providerb.timeline.Frame;
import com.livematch.mock.providerb.timeline.Frame.Reply;
import com.livematch.mock.providerb.timeline.FrameCursor;
import com.livematch.mock.providerb.timeline.ProviderResponses.ErrorBody;
import com.livematch.mock.providerb.timeline.Timeline;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The two endpoints a consumer polls. Both answer with whatever the current frame says, and a
 * request never changes the mock's state.
 */
@RestController
@RequestMapping("/provider/matches/{providerMatchId}")
public class ProviderController {

    private final Timeline timeline;
    private final FrameCursor cursor;

    public ProviderController(Timeline timeline, FrameCursor cursor) {
        this.timeline = timeline;
        this.cursor = cursor;
    }

    @GetMapping("/score")
    public ResponseEntity<Object> score(@PathVariable String providerMatchId) {
        return answer(providerMatchId, Frame::score);
    }

    @GetMapping("/commentary")
    public ResponseEntity<Object> commentary(@PathVariable String providerMatchId) {
        return answer(providerMatchId, Frame::commentary);
    }

    private ResponseEntity<Object> answer(String providerMatchId, Function<Frame, Reply> endpoint) {
        if (!timeline.providerMatchId().equals(providerMatchId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorBody("unknown match: " + providerMatchId));
        }
        Reply reply = endpoint.apply(cursor.current());
        return ResponseEntity.status(reply.status()).body(reply.body());
    }
}
