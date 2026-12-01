package com.livematch.aggregator.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import com.livematch.aggregator.domain.MatchStatus;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.domain.ScoreSnapshot;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

/** The snapshot rule: apply only when {@code (sequence, revision)} is strictly newer. */
class ScoreSnapshotRepositoryTest extends IntegrationTestBase {

    private static final String MATCH = "match-1001";
    private static final Instant NOW = Instant.parse("2026-10-22T14:00:00Z");

    @Autowired
    private ScoreSnapshotRepository snapshots;

    @Test
    void firstSnapshotIsAlwaysStored() {
        boolean applied = snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A, snapshot(1, 1, 4), NOW);

        assertThat(applied).isTrue();
        assertThat(storedRuns(Provider.PROVIDER_A)).isEqualTo(4);
    }

    @ParameterizedTest(name = "stored ({0}, {1}), incoming ({2}, {3}) -> applied: {4}")
    @CsvSource({
            // The three examples from the assignment.
            "4, 9,   5, 1,   true",   // (5, 1) is newer than (4, 9): sequence is compared first
            "4, 1,   4, 2,   true",   // (4, 2) is newer than (4, 1): same sequence, higher revision
            "4, 1,   4, 1,   false",  // (4, 1) is not newer than (4, 1)
            // The same rule from the other side.
            "5, 1,   4, 9,   false",  // lower sequence loses even with a much higher revision
            "4, 2,   4, 1,   false",  // same sequence, lower revision loses
            "4, 1,   3, 1,   false",  // plain older snapshot
            "4, 1,   5, 1,   true",   // plain newer snapshot
    })
    void appliesOnlyAStrictlyNewerVersion(long storedSequence, int storedRevision,
                                          long incomingSequence, int incomingRevision,
                                          boolean expectedApplied) {
        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A, snapshot(storedSequence, storedRevision, 100), NOW);

        boolean applied = snapshots.applyIfNewer(
                MATCH, Provider.PROVIDER_A, snapshot(incomingSequence, incomingRevision, 200), NOW);

        assertThat(applied).isEqualTo(expectedApplied);
        assertThat(storedRuns(Provider.PROVIDER_A)).isEqualTo(expectedApplied ? 200 : 100);
    }

    @Test
    void anAppliedSnapshotReplacesEveryField() {
        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A,
                new ScoreSnapshot(1, 1, MatchStatus.LIVE, 1, 11, 1, "1.0", Instant.parse("2026-10-22T14:01:00Z")), NOW);
        Instant later = NOW.plusSeconds(60);

        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A,
                new ScoreSnapshot(2, 1, MatchStatus.INNINGS_BREAK, 2, 0, 0, "0.0", null), later);

        StoredSnapshot stored = snapshots.find(MATCH, Provider.PROVIDER_A).orElseThrow();
        assertThat(stored.snapshot())
                .isEqualTo(new ScoreSnapshot(2, 1, MatchStatus.INNINGS_BREAK, 2, 0, 0, "0.0", null));
        assertThat(stored.appliedAt()).isEqualTo(later);
    }

    @Test
    void aRejectedSnapshotLeavesTheStoredRowUntouched() {
        ScoreSnapshot newer = new ScoreSnapshot(
                4, 1, MatchStatus.LIVE, 1, 10, 1, "1.1", Instant.parse("2026-10-22T14:01:00Z"));
        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A, newer, NOW);

        // Older version, but stamped with a later provider time and applied later.
        ScoreSnapshot older = new ScoreSnapshot(
                3, 1, MatchStatus.COMPLETED, 2, 8, 1, "1.0", Instant.parse("2026-10-22T15:00:00Z"));
        boolean applied = snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A, older, NOW.plusSeconds(3600));

        assertThat(applied).isFalse();
        StoredSnapshot stored = snapshots.find(MATCH, Provider.PROVIDER_A).orElseThrow();
        assertThat(stored.snapshot()).isEqualTo(newer);
        assertThat(stored.appliedAt()).isEqualTo(NOW);
    }

    @Test
    void eachProviderHasItsOwnRowAndItsOwnSequence() {
        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A, snapshot(42, 1, 98), NOW);

        // Provider B's sequence 15 is lower than Provider A's 42. That must not matter.
        boolean applied = snapshots.applyIfNewer(MATCH, Provider.PROVIDER_B, snapshot(15, 1, 97), NOW);

        assertThat(applied).isTrue();
        assertThat(storedRuns(Provider.PROVIDER_A)).isEqualTo(98);
        assertThat(storedRuns(Provider.PROVIDER_B)).isEqualTo(97);
        assertThat(snapshots.findAll()).hasSize(2);
    }

    @Test
    void oversIsStoredExactlyAsGiven() {
        snapshots.applyIfNewer(MATCH, Provider.PROVIDER_A,
                new ScoreSnapshot(1, 1, MatchStatus.LIVE, 1, 0, 0, " 12.40 (DLS) ", null), NOW);

        assertThat(snapshots.find(MATCH, Provider.PROVIDER_A).orElseThrow().snapshot().overs())
                .isEqualTo(" 12.40 (DLS) ");
    }

    private int storedRuns(Provider provider) {
        return snapshots.find(MATCH, provider).orElseThrow().snapshot().runs();
    }

    private static ScoreSnapshot snapshot(long sequence, int revision, int runs) {
        return new ScoreSnapshot(sequence, revision, MatchStatus.LIVE, 1, runs, 0, "0.0", null);
    }
}
