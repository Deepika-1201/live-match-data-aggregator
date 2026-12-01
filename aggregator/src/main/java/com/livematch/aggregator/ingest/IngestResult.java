package com.livematch.aggregator.ingest;

/**
 * What one update did to stored state.
 *
 * @param matchId           the client-facing match the update belonged to
 * @param duplicateDelivery {@code true} when a push delivery had been processed before and was
 *                          therefore skipped as a whole
 * @param snapshot          what happened to the snapshot part
 * @param commentaryApplied number of commentary items stored (new ball or higher revision)
 * @param commentaryIgnored number of commentary items left out because their revision was not higher
 */
public record IngestResult(
        String matchId,
        boolean duplicateDelivery,
        Outcome snapshot,
        int commentaryApplied,
        int commentaryIgnored) {

    static IngestResult duplicate(String matchId) {
        return new IngestResult(matchId, true, Outcome.ABSENT, 0, 0);
    }

    static IngestResult processed(String matchId, Outcome snapshot, int commentaryApplied, int commentaryIgnored) {
        return new IngestResult(matchId, false, snapshot, commentaryApplied, commentaryIgnored);
    }

    /** Commentary outcome of an update that carries at most one item, as a push event does. */
    public Outcome commentary() {
        if (commentaryApplied > 0) {
            return Outcome.APPLIED;
        }
        return commentaryIgnored > 0 ? Outcome.IGNORED : Outcome.ABSENT;
    }

    public boolean changedStoredState() {
        return snapshot == Outcome.APPLIED || commentaryApplied > 0;
    }
}
