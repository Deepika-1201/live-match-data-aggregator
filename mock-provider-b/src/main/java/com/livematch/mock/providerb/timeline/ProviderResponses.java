package com.livematch.mock.providerb.timeline;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * The JSON bodies Provider B serves, field for field as in the assignment. Field order here is
 * the field order in the response.
 */
public final class ProviderResponses {

    public static final String PROVIDER = "provider-b";

    private ProviderResponses() {
    }

    /** {@code GET /provider/matches/{id}/score} */
    public record ScoreResponse(String provider, String providerMatchId, @Nullable Snapshot snapshot) {
    }

    public record Snapshot(
            long sequence,
            int revision,
            String status,
            int innings,
            int runs,
            int wickets,
            String overs,
            String asOf) {

        /** The same scoreboard and the same tuple, stamped with a different {@code asOf}. */
        public Snapshot withAsOf(String newAsOf) {
            return new Snapshot(sequence, revision, status, innings, runs, wickets, overs, newAsOf);
        }
    }

    /** {@code GET /provider/matches/{id}/commentary}: always the full list, in sequence order. */
    public record CommentaryResponse(String provider, String providerMatchId, List<Item> items) {

        public CommentaryResponse {
            items = List.copyOf(items);
        }
    }

    public record Item(
            String ballId,
            long sequence,
            int revision,
            int innings,
            int over,
            int ball,
            String text,
            String occurredAt) {
    }

    /** Body of an error answer. */
    public record ErrorBody(String error) {
    }
}
