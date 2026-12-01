package com.livematch.aggregator.ingest.poll;

import org.jspecify.annotations.Nullable;

/**
 * One poll of Provider B did not produce a usable response: the provider was unreachable, too
 * slow, answered with an error status, or sent a body that is not valid. Stored state is left
 * as it is and the next poll tries again.
 */
public class ProviderFetchException extends RuntimeException {

    public ProviderFetchException(String message) {
        super(message);
    }

    public ProviderFetchException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
