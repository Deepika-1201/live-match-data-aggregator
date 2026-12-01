package com.livematch.aggregator.ingest.poll;

/** The two things polled from Provider B. They are fetched, applied and tracked independently. */
public enum PollResource {
    SCORE,
    COMMENTARY
}
