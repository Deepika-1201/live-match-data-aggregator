package com.livematch.aggregator.ingest;

import com.livematch.aggregator.domain.Provider;

/** A provider sent data for a match id that is not mapped to any client-facing match. */
public class UnknownProviderMatchException extends RuntimeException {

    public UnknownProviderMatchException(Provider provider, String providerMatchId) {
        super("No match is configured for providerMatchId '%s' of provider '%s'"
                .formatted(providerMatchId, provider.id()));
    }
}
