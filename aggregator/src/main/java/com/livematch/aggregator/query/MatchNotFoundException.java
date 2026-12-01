package com.livematch.aggregator.query;

/** A client asked for a match id the service does not know. */
public class MatchNotFoundException extends RuntimeException {

    public MatchNotFoundException(String matchId) {
        super("No match with id '%s'".formatted(matchId));
    }
}
