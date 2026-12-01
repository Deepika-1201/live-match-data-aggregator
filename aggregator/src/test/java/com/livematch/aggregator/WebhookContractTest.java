package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import com.livematch.aggregator.support.PushEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What each webhook response code means, and that a rejected event leaves nothing behind. */
class WebhookContractTest extends IntegrationTestBase {

    private static final String WEBHOOK = "/webhooks/provider-a";

    @ParameterizedTest(name = "{0}")
    @MethodSource("eventsWithAnInvalidField")
    void anEventWithAMissingOrInvalidFieldIsRejectedWith400(String description, PushEvent event, String offendingField) {
        ApiResponse response = push(event);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.contentType()).startsWith("application/problem+json");
        List<String> fields = response.read("$.errors[*].field");
        assertThat(fields).contains(offendingField);
        assertNothingWasStored();
    }

    static Stream<Arguments> eventsWithAnInvalidField() {
        return Stream.of(
                Arguments.of("deliveryId missing", validEvent().without("deliveryId"), "deliveryId"),
                Arguments.of("deliveryId blank", validEvent().with("deliveryId", "  "), "deliveryId"),
                Arguments.of("provider missing", validEvent().without("provider"), "provider"),
                Arguments.of("provider is not provider-a", validEvent().with("provider", "provider-b"), "provider"),
                Arguments.of("providerMatchId missing", validEvent().without("providerMatchId"), "providerMatchId"),
                Arguments.of("snapshot.sequence missing", validEvent().withSnapshotField("sequence", null), "snapshot.sequence"),
                Arguments.of("snapshot.revision below 1", validEvent().withSnapshotField("revision", 0), "snapshot.revision"),
                Arguments.of("snapshot.status missing", validEvent().withSnapshotField("status", null), "snapshot.status"),
                Arguments.of("snapshot.innings below 1", validEvent().withSnapshotField("innings", 0), "snapshot.innings"),
                Arguments.of("snapshot.runs negative", validEvent().withSnapshotField("runs", -1), "snapshot.runs"),
                Arguments.of("snapshot.wickets negative", validEvent().withSnapshotField("wickets", -1), "snapshot.wickets"),
                Arguments.of("snapshot.overs missing", validEvent().withSnapshotField("overs", null), "snapshot.overs"),
                Arguments.of("commentary.ballId blank", validEvent().withCommentaryField("ballId", ""), "commentary.ballId"),
                Arguments.of("commentary.sequence missing", validEvent().withCommentaryField("sequence", null), "commentary.sequence"),
                Arguments.of("commentary.revision below 1", validEvent().withCommentaryField("revision", 0), "commentary.revision"),
                Arguments.of("commentary.innings below 1", validEvent().withCommentaryField("innings", 0), "commentary.innings"),
                Arguments.of("commentary.over missing", validEvent().withCommentaryField("over", null), "commentary.over"),
                Arguments.of("commentary.ball missing", validEvent().withCommentaryField("ball", null), "commentary.ball"),
                Arguments.of("commentary.text missing", validEvent().withCommentaryField("text", null), "commentary.text"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bodiesThatCannotBeRead")
    void aBodyThatCannotBeReadIsRejectedWith400(String description, String body) {
        ApiResponse response = api.postJson(WEBHOOK, body);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.contentType()).startsWith("application/problem+json");
        assertThat(response.<String>read("$.title")).isEqualTo("Malformed request body");
        assertNothingWasStored();
    }

    static Stream<Arguments> bodiesThatCannotBeRead() {
        return Stream.of(
                Arguments.of("not JSON", "{ this is not json"),
                Arguments.of("empty body", ""),
                Arguments.of("unknown status value", validEvent().withSnapshotField("status", "rain_delay").json()),
                Arguments.of("sequence is not an integer", validEvent().withSnapshotField("sequence", 4.7).json()),
                Arguments.of("runs is not a number", validEvent().withSnapshotField("runs", "many").json()),
                Arguments.of("occurredAt is not a timestamp", validEvent().with("occurredAt", "yesterday").json()));
    }

    @Test
    void anEventWithNeitherSnapshotNorCommentaryIsRejectedWith400() {
        ApiResponse response = push(delivery("d-empty"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>read("$.detail")).contains("snapshot", "commentary");
        assertNothingWasStored();
    }

    @Test
    void anUnmappedProviderMatchIdIsRejectedWith422() {
        ApiResponse response = push(validEvent().providerMatchId("a-match-9999"));

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.contentType()).startsWith("application/problem+json");
        assertThat(response.<String>read("$.detail")).contains("a-match-9999");
        assertNothingWasStored();
    }

    @Test
    void providerBsMatchIdIsNotAcceptedOnProviderAsWebhook() {
        ApiResponse response = push(validEvent().providerMatchId("b-match-1001"));

        assertThat(response.status()).isEqualTo(422);
        assertNothingWasStored();
    }

    @Test
    void aRejectedEventDoesNotUseUpItsDeliveryId() {
        ApiResponse rejected = push(delivery("d1").snapshot(1, 0, "live", 1, 4, 0, "0.4"));
        assertThat(rejected.status()).isEqualTo(400);

        // The provider fixes the event and sends it again under the same deliveryId.
        ApiResponse fixed = push(delivery("d1").snapshot(1, 1, "live", 1, 4, 0, "0.4"));

        assertThat(fixed.status()).isEqualTo(200);
        assertThat(fixed.<String>read("$.result")).isEqualTo("processed");
        assertThat(clientScore()).isEqualTo("4/0 in 0.4");
    }

    @Test
    void unknownFieldsAreIgnoredSoTheProviderCanAddFields() {
        ApiResponse response = push(validEvent().with("venue", "Eden Park").with("schemaVersion", 7));

        assertThat(response.status()).isEqualTo(200);
        assertThat(clientScore()).isEqualTo("4/0 in 0.4");
    }

    @Test
    void occurredAtIsOptional() {
        ApiResponse response = push(validEvent().without("occurredAt"));

        assertThat(response.status()).isEqualTo(200);
        assertThat(getScore().<Object>read("$.providerTime")).isNull();
    }

    @Test
    void overAndBallAreDescriptiveAndNotValidatedAgainstOvers() {
        ApiResponse response = push(delivery("d1")
                .snapshot(1, 1, "live", 1, 4, 0, "0.4")
                .ball("b1", 1, 1, 1, 37, 11, "does not match the overs string, and that is fine"));

        assertThat(response.status()).isEqualTo(200);
        assertThat(getCommentary().<Integer>read("$.items[0].over")).isEqualTo(37);
        assertThat(getCommentary().<Integer>read("$.items[0].ball")).isEqualTo(11);
    }

    @Test
    void aBodyThatIsNotJsonContentIsRejectedWith415() {
        ApiResponse response = api.post(WEBHOOK, "text/plain", validEvent().json());

        assertThat(response.status()).isEqualTo(415);
        assertNothingWasStored();
    }

    @Test
    void theWebhookOnlyAcceptsPost() {
        assertThat(api.get(WEBHOOK).status()).isEqualTo(405);
    }

    private static PushEvent validEvent() {
        return delivery("d1").snapshot(1, 1, "live", 1, 4, 0, "0.4").ball("b1", 1, 1, 1, 0, 4, "four");
    }

    private void assertNothingWasStored() {
        assertThat(rowCount("push_deliveries")).isZero();
        assertThat(rowCount("score_snapshots")).isZero();
        assertThat(rowCount("commentary_items")).isZero();
    }
}
