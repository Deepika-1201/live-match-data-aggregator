package com.livematch.aggregator.ingest;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import com.livematch.aggregator.catalog.MatchCatalog;
import com.livematch.aggregator.catalog.ProviderLink;
import com.livematch.aggregator.domain.CommentaryItem;
import com.livematch.aggregator.domain.MatchUpdate;
import com.livematch.aggregator.store.CommentaryRepository;
import com.livematch.aggregator.store.PushDeliveryLedger;
import com.livematch.aggregator.store.ScoreSnapshotRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one place where provider data becomes stored state. The push path and the poll path both
 * end here, so the snapshot rule, the revision rule and the duplicate rule are applied the same
 * way no matter how the data arrived.
 */
@Service
public class IngestionService {

    private final MatchCatalog catalog;
    private final PushDeliveryLedger deliveries;
    private final ScoreSnapshotRepository snapshots;
    private final CommentaryRepository commentary;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public IngestionService(MatchCatalog catalog,
                            PushDeliveryLedger deliveries,
                            ScoreSnapshotRepository snapshots,
                            CommentaryRepository commentary,
                            PlatformTransactionManager transactionManager,
                            Clock clock) {
        this.catalog = catalog;
        this.deliveries = deliveries;
        this.snapshots = snapshots;
        this.commentary = commentary;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Applies one webhook delivery. Processing the same {@code (provider, deliveryId)} again
     * leaves stored state unchanged and reports the delivery as a duplicate.
     *
     * @throws UnknownProviderMatchException when the provider match id is not mapped
     */
    public IngestResult ingestPush(MatchUpdate update, String deliveryId) {
        return apply(update, Objects.requireNonNull(deliveryId, "deliveryId"));
    }

    /**
     * Applies one poll response. A poll has no delivery identity; the snapshot and revision
     * rules alone make repeating it harmless.
     *
     * @throws UnknownProviderMatchException when the provider match id is not mapped
     */
    public IngestResult ingestPoll(MatchUpdate update) {
        return apply(update, null);
    }

    private IngestResult apply(MatchUpdate update, @Nullable String deliveryId) {
        ProviderLink link = catalog.resolve(update.provider(), update.providerMatchId())
                .orElseThrow(() -> new UnknownProviderMatchException(update.provider(), update.providerMatchId()));
        String matchId = link.matchId();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);

        // One transaction for the whole update. The ledger row, the snapshot and the commentary
        // are committed together or not at all, so a crash can never leave a delivery marked as
        // processed without its effects, or its effects stored without the mark.
        IngestResult result = transaction.execute(status -> {
            if (deliveryId != null && !deliveries.recordIfFirst(update.provider(), deliveryId, matchId, now)) {
                return IngestResult.duplicate(matchId);
            }

            Outcome snapshotOutcome = Outcome.ABSENT;
            if (update.snapshot() != null) {
                boolean applied = snapshots.applyIfNewer(matchId, update.provider(), update.snapshot(), now);
                snapshotOutcome = applied ? Outcome.APPLIED : Outcome.IGNORED;
            }

            // Commentary is independent of the snapshot: a late ball is stored even when the
            // snapshot that came with it was too old to apply.
            int commentaryApplied = 0;
            for (CommentaryItem item : update.commentary()) {
                if (commentary.applyIfNewerRevision(matchId, update.provider(), item, now)) {
                    commentaryApplied++;
                }
            }
            int commentaryIgnored = update.commentary().size() - commentaryApplied;

            return IngestResult.processed(matchId, snapshotOutcome, commentaryApplied, commentaryIgnored);
        });
        return Objects.requireNonNull(result);
    }
}
