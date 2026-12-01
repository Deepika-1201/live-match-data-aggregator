package com.livematch.mock.providerb.timeline;

import com.livematch.mock.providerb.scenario.Scenario.FrameType;

/**
 * One poll-visible state of the provider: what each of the two endpoints answers while this
 * frame is the current one.
 */
public record Frame(int index, String label, FrameType type, Reply score, Reply commentary) {

    /** An HTTP status and the JSON body to send with it. */
    public record Reply(int status, Object body) {

        public static Reply ok(Object body) {
            return new Reply(200, body);
        }
    }
}
