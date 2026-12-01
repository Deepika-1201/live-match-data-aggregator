package com.livematch.aggregator.ingest.poll;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.function.Supplier;

import com.livematch.aggregator.catalog.MatchCatalog;
import com.livematch.aggregator.catalog.ProviderLink;
import com.livematch.aggregator.domain.MatchUpdate;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.ingest.IngestResult;
import com.livematch.aggregator.ingest.IngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Pulls Provider B's score and commentary and hands them to the same ingestion code the
 * webhook uses.
 *
 * <p>Score and commentary are separate requests and separate transactions. A failure of one
 * does not stop the other, and any failure leaves stored state exactly as it was: the read API
 * keeps serving the last good data and the next cycle simply tries again. Because every
 * successful poll carries the provider's full current state, a missed poll costs freshness and
 * nothing else.
 */
@Component
public class ProviderBPoller {

    private static final Logger log = LoggerFactory.getLogger(ProviderBPoller.class);

    private final MatchCatalog catalog;
    private final ProviderBClient client;
    private final IngestionService ingestion;
    private final PollHealthRegistry health;
    private final Clock clock;

    public ProviderBPoller(MatchCatalog catalog,
                           ProviderBClient client,
                           IngestionService ingestion,
                           PollHealthRegistry health,
                           Clock clock) {
        this.catalog = catalog;
        this.client = client;
        this.ingestion = ingestion;
        this.health = health;
        this.clock = clock;
    }

    /** One poll cycle: every match Provider B feeds, score first, then commentary. Never throws. */
    public void pollAll() {
        for (ProviderLink link : catalog.linksFor(Provider.PROVIDER_B)) {
            String providerMatchId = link.providerMatchId();
            poll(link, PollResource.SCORE, () -> client.fetchScore(providerMatchId).toMatchUpdate());
            poll(link, PollResource.COMMENTARY, () -> client.fetchCommentary(providerMatchId).toMatchUpdate());
        }
    }

    private void poll(ProviderLink link, PollResource resource, Supplier<MatchUpdate> fetch) {
        PollHealthRegistry.Key key = new PollHealthRegistry.Key(link.matchId(), link.provider(), resource);
        try {
            IngestResult result = ingestion.ingestPoll(fetch.get());

            int failuresBefore = health.recordSuccess(key, now());
            if (failuresBefore > 0) {
                log.info("poll provider-b match={} {} recovered after {} failed attempt(s)",
                        link.matchId(), resource, failuresBefore);
            }
            if (result.changedStoredState()) {
                log.info("poll provider-b match={} {} {}", link.matchId(), resource, describe(resource, result));
            } else {
                log.debug("poll provider-b match={} {} nothing newer, state unchanged", link.matchId(), resource);
            }
        } catch (RuntimeException e) {
            // Deliberately broad: whatever goes wrong with one resource of one match must not
            // stop the other resource, the other matches or the next cycle.
            int failures = health.recordFailure(key, now(), e.getMessage());
            if (failures == 1) {
                log.warn("poll provider-b match={} {} failed: {}. Serving the last good state.",
                        link.matchId(), resource, e.getMessage());
            } else {
                log.debug("poll provider-b match={} {} failed again ({} in a row): {}",
                        link.matchId(), resource, failures, e.getMessage());
            }
        }
    }

    private static String describe(PollResource resource, IngestResult result) {
        if (resource == PollResource.SCORE) {
            return "newer snapshot applied";
        }
        return "%d item(s) applied, %d unchanged".formatted(result.commentaryApplied(), result.commentaryIgnored());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
