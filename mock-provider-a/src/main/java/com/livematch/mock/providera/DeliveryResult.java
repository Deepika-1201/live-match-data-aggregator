package com.livematch.mock.providera;

import org.jspecify.annotations.Nullable;

/**
 * How one delivery ended.
 *
 * @param attempts     how many times the event was sent, the first attempt included
 * @param status       HTTP status of the final answer; {@code null} when no answer was received
 * @param responseBody body of the final answer; {@code null} when no answer was received
 * @param failure      why the last attempt failed; {@code null} when it was acknowledged
 */
public record DeliveryResult(
        Outcome outcome,
        int attempts,
        @Nullable Integer status,
        @Nullable String responseBody,
        @Nullable String failure) {

    public enum Outcome {

        /** A 2xx answer: the receiver has stored the delivery. */
        ACKNOWLEDGED,

        /** A 4xx answer: the receiver will never accept this event, so it was not retried. */
        REJECTED,

        /** Every attempt failed with a 5xx answer, a timeout or a connection error. */
        GAVE_UP
    }

    public boolean acknowledged() {
        return outcome == Outcome.ACKNOWLEDGED;
    }
}
