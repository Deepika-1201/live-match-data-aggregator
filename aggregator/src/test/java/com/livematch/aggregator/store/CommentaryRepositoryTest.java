package com.livematch.aggregator.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import com.livematch.aggregator.domain.CommentaryItem;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The commentary rule: one row per ball, replaced only by a higher revision. */
class CommentaryRepositoryTest extends IntegrationTestBase {

    private static final String MATCH = "match-1001";
    private static final Instant NOW = Instant.parse("2026-10-22T14:00:00Z");

    @Autowired
    private CommentaryRepository commentary;

    @Test
    void aNewBallIsStored() {
        boolean applied = commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b1", 1, 1, "four"), NOW);

        assertThat(applied).isTrue();
        assertThat(texts(Provider.PROVIDER_A)).containsExactly("four");
    }

    @Test
    void aHigherRevisionReplacesTheStoredItem() {
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b2", 2, 1, "out"), NOW);

        boolean applied = commentary.applyIfNewerRevision(
                MATCH, Provider.PROVIDER_A, ball("b2", 2, 2, "out, review stays out"), NOW);

        assertThat(applied).isTrue();
        List<StoredCommentaryItem> stored = commentary.findInDisplayOrder(MATCH, Provider.PROVIDER_A);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).item().revision()).isEqualTo(2);
        assertThat(stored.get(0).item().text()).isEqualTo("out, review stays out");
    }

    @Test
    void aHigherRevisionReplacesEveryFieldOfTheItemNotOnlyItsText() {
        Instant later = NOW.plusSeconds(90);
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A,
                new CommentaryItem("b2", 2, 1, 1, 0, 5, "out", Instant.parse("2026-10-22T14:00:40Z")), NOW);

        // The correction also moves the ball: another sequence, innings, over and ball number.
        CommentaryItem correction =
                new CommentaryItem("b2", 7, 2, 2, 3, 1, "not out, and it was the other innings", null);
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, correction, later);

        List<StoredCommentaryItem> stored = commentary.findInDisplayOrder(MATCH, Provider.PROVIDER_A);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).item()).isEqualTo(correction);
        assertThat(stored.get(0).appliedAt()).isEqualTo(later);
    }

    @Test
    void anEqualRevisionLeavesTheStoredTextAsItIs() {
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b2", 2, 1, "out"), NOW);

        boolean applied = commentary.applyIfNewerRevision(
                MATCH, Provider.PROVIDER_A, ball("b2", 2, 1, "same revision, different text"), NOW);

        assertThat(applied).isFalse();
        assertThat(texts(Provider.PROVIDER_A)).containsExactly("out");
    }

    @Test
    void aLowerRevisionLeavesTheStoredTextAsItIs() {
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b2", 2, 3, "third wording"), NOW);

        boolean applied = commentary.applyIfNewerRevision(
                MATCH, Provider.PROVIDER_A, ball("b2", 2, 2, "second wording, arriving late"), NOW);

        assertThat(applied).isFalse();
        assertThat(texts(Provider.PROVIDER_A)).containsExactly("third wording");
    }

    @Test
    void ballsComeBackInSequenceOrderRegardlessOfArrivalOrder() {
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b4", 4, 1, "fourth"), NOW);
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b1", 1, 1, "first"), NOW);
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("b3", 3, 1, "third"), NOW);

        assertThat(texts(Provider.PROVIDER_A)).containsExactly("first", "third", "fourth");
    }

    @Test
    void theSameBallIdFromTwoProvidersIsTwoSeparateRows() {
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, ball("inn1-0.1", 1, 1, "A's wording"), NOW);
        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_B, ball("inn1-0.1", 10, 1, "B's wording"), NOW);

        assertThat(texts(Provider.PROVIDER_A)).containsExactly("A's wording");
        assertThat(texts(Provider.PROVIDER_B)).containsExactly("B's wording");
        assertThat(commentary.count(MATCH, Provider.PROVIDER_A)).isEqualTo(1);
        assertThat(commentary.count(MATCH, Provider.PROVIDER_B)).isEqualTo(1);
    }

    @Test
    void descriptiveFieldsAndTextAreStoredAsGiven() {
        CommentaryItem item = new CommentaryItem(
                "inn1-12.4", 42, 1, 1, 12, 4, "  Full & straight — driven for \"four\".  ",
                Instant.parse("2026-10-22T14:03:11Z"));

        commentary.applyIfNewerRevision(MATCH, Provider.PROVIDER_A, item, NOW);

        assertThat(commentary.findInDisplayOrder(MATCH, Provider.PROVIDER_A))
                .extracting(StoredCommentaryItem::item)
                .containsExactly(item);
    }

    @Test
    void countIsZeroWhenNothingIsStored() {
        assertThat(commentary.count(MATCH, Provider.PROVIDER_A)).isZero();
        assertThat(commentary.findInDisplayOrder(MATCH, Provider.PROVIDER_A)).isEmpty();
    }

    private List<String> texts(Provider provider) {
        return commentary.findInDisplayOrder(MATCH, provider).stream()
                .map(stored -> stored.item().text())
                .toList();
    }

    private static CommentaryItem ball(String ballId, long sequence, int revision, String text) {
        return new CommentaryItem(ballId, sequence, revision, 1, 0, (int) sequence, text, null);
    }
}
