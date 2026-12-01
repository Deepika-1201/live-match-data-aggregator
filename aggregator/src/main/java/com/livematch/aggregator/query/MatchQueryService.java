package com.livematch.aggregator.query;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import com.livematch.aggregator.catalog.Match;
import com.livematch.aggregator.catalog.MatchCatalog;
import com.livematch.aggregator.catalog.ProviderLink;
import com.livematch.aggregator.domain.CommentaryItem;
import com.livematch.aggregator.domain.MatchStatus;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.domain.ScoreSnapshot;
import com.livematch.aggregator.query.MatchViews.Commentary;
import com.livematch.aggregator.query.MatchViews.CommentaryEntry;
import com.livematch.aggregator.query.MatchViews.MatchDetail;
import com.livematch.aggregator.query.MatchViews.MatchList;
import com.livematch.aggregator.query.MatchViews.MatchSummary;
import com.livematch.aggregator.query.MatchViews.Score;
import com.livematch.aggregator.query.MatchViews.ScoreDetail;
import com.livematch.aggregator.store.CommentaryRepository;
import com.livematch.aggregator.store.ScoreSnapshotRepository;
import com.livematch.aggregator.store.StoredCommentaryItem;
import com.livematch.aggregator.store.StoredSnapshot;
import org.springframework.stereotype.Service;

/**
 * Builds the single client view out of what the providers sent.
 *
 * <p><b>Precedence rule.</b> Every match lists its providers in a configured order. For the
 * score, and separately for the commentary, the view is taken whole from the first provider in
 * that order that has stored data for it. Data from two providers is never merged and their
 * sequence numbers are never compared.
 *
 * <p>Reads always return the last stored state. A provider that is currently failing does not
 * change what is served.
 */
@Service
public class MatchQueryService {

    /** Reported for a known match that no provider has published a snapshot for yet. */
    private static final MatchStatus STATUS_BEFORE_FIRST_SNAPSHOT = MatchStatus.SCHEDULED;

    private final MatchCatalog catalog;
    private final ScoreSnapshotRepository snapshots;
    private final CommentaryRepository commentary;

    public MatchQueryService(MatchCatalog catalog, ScoreSnapshotRepository snapshots, CommentaryRepository commentary) {
        this.catalog = catalog;
        this.snapshots = snapshots;
        this.commentary = commentary;
    }

    public MatchList listMatches() {
        // One query for all matches instead of one query per match.
        Map<String, Map<Provider, StoredSnapshot>> snapshotsByMatch = new HashMap<>();
        for (StoredSnapshot stored : snapshots.findAll()) {
            snapshotsByMatch.computeIfAbsent(stored.matchId(), id -> new HashMap<>()).put(stored.provider(), stored);
        }

        List<MatchSummary> summaries = catalog.matches().stream()
                .map(match -> {
                    Map<Provider, StoredSnapshot> ofMatch = snapshotsByMatch.getOrDefault(match.id(), Map.of());
                    Optional<StoredSnapshot> served =
                            fromFirstProviderWithData(match, provider -> Optional.ofNullable(ofMatch.get(provider)));
                    return new MatchSummary(match.id(), match.title(), statusOf(served), scoreOf(served));
                })
                .toList();
        return new MatchList(summaries);
    }

    public MatchDetail match(String matchId) {
        Match match = requireMatch(matchId);
        Optional<StoredSnapshot> served = servedSnapshot(match);
        return new MatchDetail(
                match.id(),
                match.title(),
                statusOf(served),
                scoreOf(served),
                served.map(StoredSnapshot::provider).orElse(null),
                served.map(StoredSnapshot::appliedAt).orElse(null));
    }

    public ScoreDetail score(String matchId) {
        Match match = requireMatch(matchId);
        Optional<StoredSnapshot> served = servedSnapshot(match);
        if (served.isEmpty()) {
            return new ScoreDetail(
                    match.id(), STATUS_BEFORE_FIRST_SNAPSHOT, null, null, null, null, null, null, null, null, null);
        }
        StoredSnapshot stored = served.get();
        ScoreSnapshot snapshot = stored.snapshot();
        return new ScoreDetail(
                match.id(),
                snapshot.status(),
                snapshot.innings(),
                snapshot.runs(),
                snapshot.wickets(),
                snapshot.overs(),
                stored.provider(),
                snapshot.sequence(),
                snapshot.revision(),
                snapshot.providerTime(),
                stored.appliedAt());
    }

    public Commentary commentary(String matchId) {
        Match match = requireMatch(matchId);
        Optional<ProviderCommentary> served = fromFirstProviderWithData(match, provider -> {
            List<StoredCommentaryItem> items = commentary.findInDisplayOrder(match.id(), provider);
            return items.isEmpty() ? Optional.empty() : Optional.of(new ProviderCommentary(provider, items));
        });
        if (served.isEmpty()) {
            return new Commentary(match.id(), null, List.of());
        }
        List<CommentaryEntry> entries = served.get().items().stream()
                .map(MatchQueryService::toEntry)
                .toList();
        return new Commentary(match.id(), served.get().provider(), entries);
    }

    private Optional<StoredSnapshot> servedSnapshot(Match match) {
        return fromFirstProviderWithData(match, provider -> snapshots.find(match.id(), provider));
    }

    /**
     * The precedence rule in code: walk the match's providers in configured order and take the
     * data of the first one that has any.
     */
    private static <T> Optional<T> fromFirstProviderWithData(Match match, Function<Provider, Optional<T>> dataOf) {
        for (ProviderLink link : match.links()) {
            Optional<T> data = dataOf.apply(link.provider());
            if (data.isPresent()) {
                return data;
            }
        }
        return Optional.empty();
    }

    private Match requireMatch(String matchId) {
        return catalog.find(matchId).orElseThrow(() -> new MatchNotFoundException(matchId));
    }

    private static MatchStatus statusOf(Optional<StoredSnapshot> served) {
        return served.map(stored -> stored.snapshot().status()).orElse(STATUS_BEFORE_FIRST_SNAPSHOT);
    }

    private static Score scoreOf(Optional<StoredSnapshot> served) {
        return served
                .map(StoredSnapshot::snapshot)
                .map(snapshot -> new Score(snapshot.innings(), snapshot.runs(), snapshot.wickets(), snapshot.overs()))
                .orElse(null);
    }

    private static CommentaryEntry toEntry(StoredCommentaryItem stored) {
        CommentaryItem item = stored.item();
        return new CommentaryEntry(
                item.ballId(),
                item.sequence(),
                item.revision(),
                item.innings(),
                item.over(),
                item.ball(),
                item.text(),
                item.providerTime(),
                stored.appliedAt());
    }

    private record ProviderCommentary(Provider provider, List<StoredCommentaryItem> items) {
    }
}
