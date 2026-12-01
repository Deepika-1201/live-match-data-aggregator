package com.livematch.aggregator.ingest.push;

/** The event is well-formed JSON with valid fields, but cannot be processed as it is. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }
}
