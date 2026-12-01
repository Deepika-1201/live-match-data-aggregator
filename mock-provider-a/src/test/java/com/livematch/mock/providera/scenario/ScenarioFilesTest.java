package com.livematch.mock.providera.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.livematch.mock.providera.scenario.Scenario.Step;
import com.livematch.mock.providera.support.TestSetup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The bundled scenario files are the graded deliveries, so their content is checked here: each
 * one deterministically contains every delivery pattern the assignment requires of the push
 * generator.
 */
class ScenarioFilesTest {

    private final ScenarioLoader loader = TestSetup.scenarioLoader();

    // ---- the worked example, row by row ----

    @Test
    void theWorkedExampleListsTheSixArrivalsOfTheAssignmentInOrder() {
        List<PushEvent> events = eventsOf("worked-example");

        assertThat(events).extracting(PushEvent::deliveryId)
                .containsExactly("d1", "d2", "d2", "d4", "d3", "d5");
        assertThat(events).extracting(event -> tuple(event.snapshot()))
                .containsExactly("(1,1)", "(2,1)", "(2,1)", "(4,1)", "(3,1)", "(4,1)");
        assertThat(events).extracting(event -> score(event.snapshot()))
                .containsExactly("4/0 in 0.4", "4/1 in 0.5", "4/1 in 0.5", "10/1 in 1.1", "8/1 in 1.0", "10/1 in 1.1");
        assertThat(events).extracting(event -> event.commentary().ballId())
                .containsExactly("b1", "b2", "b2", "b4", "b3", "b2");
        assertThat(events).extracting(event -> event.commentary().revision())
                .containsExactly(1, 1, 1, 1, 1, 2);
        assertThat(events.get(0).commentary().text()).isEqualTo("four");
        assertThat(events.get(1).commentary().text()).isEqualTo("out");
        assertThat(events.get(5).commentary().text()).isEqualTo("out, review stays out");
    }

    // ---- the five required delivery patterns, in every bundled scenario ----

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void containsOrderedDelivery(String scenario) {
        List<PushEvent> events = eventsOf(scenario);

        // Two deliveries in a row where both the snapshot and the commentary move forward.
        boolean found = false;
        for (int i = 1; i < events.size(); i++) {
            PushEvent before = events.get(i - 1);
            PushEvent after = events.get(i);
            if (before.snapshot() != null && after.snapshot() != null
                    && before.commentary() != null && after.commentary() != null
                    && isNewer(after.snapshot(), before.snapshot())
                    && after.commentary().sequence() > before.commentary().sequence()) {
                found = true;
            }
        }
        assertThat(found).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void containsARepeatedDeliveryIdAndEveryRepeatCarriesTheIdenticalEvent(String scenario) {
        Map<String, PushEvent> firstSeen = new HashMap<>();
        int repeats = 0;
        for (PushEvent event : eventsOf(scenario)) {
            PushEvent original = firstSeen.putIfAbsent(event.deliveryId(), event);
            if (original != null) {
                repeats++;
                assertThat(event).isEqualTo(original);
            }
        }
        assertThat(repeats).isPositive();
    }

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void containsAHigherCommentarySequenceArrivingBeforeALowerOne(String scenario) {
        List<PushEvent> events = eventsOf(scenario);
        Map<String, Long> firstSequenceByBall = new HashMap<>();
        long highestSoFar = Long.MIN_VALUE;
        boolean found = false;

        for (PushEvent event : events) {
            if (event.commentary() == null) {
                continue;
            }
            boolean newBall = firstSequenceByBall.putIfAbsent(event.commentary().ballId(), event.commentary().sequence()) == null;
            // A ball seen for the first time, below a sequence that has already been delivered.
            if (newBall && event.commentary().sequence() < highestSoFar) {
                found = true;
            }
            highestSoFar = Math.max(highestSoFar, event.commentary().sequence());
        }
        assertThat(found).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void containsAnOlderSnapshotDeliveredAfterANewerOne(String scenario) {
        Map<String, PushEvent> firstSeen = new HashMap<>();
        PushEvent.Snapshot newestSoFar = null;
        boolean found = false;

        for (PushEvent event : eventsOf(scenario)) {
            boolean firstDelivery = firstSeen.putIfAbsent(event.deliveryId(), event) == null;
            if (event.snapshot() == null) {
                continue;
            }
            // Not a retry: a different delivery whose snapshot is older than one already sent.
            if (firstDelivery && newestSoFar != null && isNewer(newestSoFar, event.snapshot())) {
                found = true;
            }
            if (newestSoFar == null || isNewer(event.snapshot(), newestSoFar)) {
                newestSoFar = event.snapshot();
            }
        }
        assertThat(found).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void containsACorrectionOfAnEarlierBall(String scenario) {
        Map<String, PushEvent> latestByBall = new HashMap<>();
        boolean found = false;

        for (PushEvent event : eventsOf(scenario)) {
            if (event.commentary() == null) {
                continue;
            }
            PushEvent earlier = latestByBall.get(event.commentary().ballId());
            // A correction: a new deliveryId, the same ballId, a higher revision.
            if (earlier != null
                    && !earlier.deliveryId().equals(event.deliveryId())
                    && event.commentary().revision() > earlier.commentary().revision()) {
                found = true;
                assertThat(event.commentary().text()).isNotEqualTo(earlier.commentary().text());
            }
            if (earlier == null || event.commentary().revision() > earlier.commentary().revision()) {
                latestByBall.put(event.commentary().ballId(), event);
            }
        }
        assertThat(found).isTrue();
    }

    // ---- shape of every event ----

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void everyEventIsFromProviderAForTheAssignmentsMatchAndCarriesData(String scenario) {
        for (PushEvent event : eventsOf(scenario)) {
            assertThat(event.provider()).isEqualTo("provider-a");
            assertThat(event.providerMatchId()).isEqualTo("a-match-1001");
            assertThat(event.occurredAt()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
            assertThat(event.snapshot() != null || event.commentary() != null).isTrue();
            if (event.snapshot() != null) {
                assertThat(event.snapshot().status())
                        .isIn("scheduled", "live", "innings_break", "completed", "abandoned");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"worked-example", "full-match"})
    void loadingAScenarioTwiceGivesExactlyTheSameDeliveries(String scenario) {
        assertThat(loader.load(scenario)).isEqualTo(loader.load(scenario));
    }

    // ---- the full match ----

    @Test
    void theFullMatchRunsFromScheduledToCompletedWithSnapshotOnlyAndCommentaryOnlyEvents() {
        List<PushEvent> events = eventsOf("full-match");

        assertThat(events).hasSize(20);
        assertThat(events.get(0).snapshot().status()).isEqualTo("scheduled");
        assertThat(events).filteredOn(event -> event.snapshot() != null)
                .extracting(event -> event.snapshot().status())
                .contains("live", "innings_break", "completed");
        assertThat(events).anyMatch(event -> event.snapshot() != null && event.commentary() == null);
        assertThat(events).anyMatch(event -> event.snapshot() == null && event.commentary() != null);
    }

    @Test
    void theFullMatchContainsAScoreCorrection() {
        List<PushEvent> events = eventsOf("full-match");

        // The same snapshot sequence delivered again with a higher revision and a different score.
        assertThat(events).anyMatch(event -> event.snapshot() != null
                && event.snapshot().sequence() == 8 && event.snapshot().revision() == 1 && event.snapshot().runs() == 9);
        assertThat(events).anyMatch(event -> event.snapshot() != null
                && event.snapshot().sequence() == 8 && event.snapshot().revision() == 2 && event.snapshot().runs() == 11);
    }

    @Test
    void anUnknownScenarioNameIsRejected() {
        assertThatThrownBy(() -> loader.load("no-such-scenario"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no-such-scenario");
    }

    private List<PushEvent> eventsOf(String scenario) {
        return loader.load(scenario).steps().stream().map(Step::event).toList();
    }

    private static boolean isNewer(PushEvent.Snapshot candidate, PushEvent.Snapshot reference) {
        return candidate.sequence() > reference.sequence()
                || (candidate.sequence() == reference.sequence() && candidate.revision() > reference.revision());
    }

    private static String tuple(PushEvent.Snapshot snapshot) {
        return "(%d,%d)".formatted(snapshot.sequence(), snapshot.revision());
    }

    private static String score(PushEvent.Snapshot snapshot) {
        return "%d/%d in %s".formatted(snapshot.runs(), snapshot.wickets(), snapshot.overs());
    }
}
