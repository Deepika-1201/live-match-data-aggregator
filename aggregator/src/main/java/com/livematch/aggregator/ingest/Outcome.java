package com.livematch.aggregator.ingest;

/** What happened to one part (snapshot or commentary) of an update. */
public enum Outcome {

    /** Stored: it was the first one or it was newer than what was stored. */
    APPLIED,

    /** Valid but not newer than what is stored. Nothing changed. */
    IGNORED,

    /** The update did not carry this part. */
    ABSENT
}
