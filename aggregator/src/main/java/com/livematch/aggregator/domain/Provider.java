package com.livematch.aggregator.domain;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * A data provider the aggregator ingests from.
 *
 * <p>Each provider numbers its sequences independently, so nothing in this code base ever
 * compares a sequence from one provider with a sequence from another.
 */
public enum Provider {

    /** Pushes webhook events to the aggregator. */
    PROVIDER_A("provider-a"),

    /** Exposes HTTP endpoints that the aggregator polls. */
    PROVIDER_B("provider-b");

    private final String id;

    Provider(String id) {
        this.id = id;
    }

    /** The id used in provider payloads, in the database and in API responses. */
    @JsonValue
    public String id() {
        return id;
    }

    public static Provider fromId(String id) {
        for (Provider provider : values()) {
            if (provider.id.equals(id)) {
                return provider;
            }
        }
        throw new IllegalArgumentException("Unknown provider: " + id);
    }

    @Override
    public String toString() {
        return id;
    }
}
