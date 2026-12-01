package com.livematch.aggregator.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Match status as published by a provider. The aggregator stores it and never derives it. */
public enum MatchStatus {

    SCHEDULED("scheduled"),
    LIVE("live"),
    INNINGS_BREAK("innings_break"),
    COMPLETED("completed"),
    ABANDONED("abandoned");

    private final String wireValue;

    MatchStatus(String wireValue) {
        this.wireValue = wireValue;
    }

    /** The value used in provider payloads, in the database and in API responses. */
    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    /** Rejects anything outside the five known values, so an unknown status fails validation. */
    @JsonCreator
    public static MatchStatus fromWireValue(String value) {
        for (MatchStatus status : values()) {
            if (status.wireValue.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown match status: " + value);
    }

    @Override
    public String toString() {
        return wireValue;
    }
}
