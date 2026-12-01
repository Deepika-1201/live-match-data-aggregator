package com.livematch.aggregator.catalog;

import java.util.List;

/**
 * A match the service knows.
 *
 * @param id    the id clients use
 * @param links provider mappings in precedence order, primary first
 */
public record Match(String id, String title, List<ProviderLink> links) {

    public Match {
        links = List.copyOf(links);
    }
}
