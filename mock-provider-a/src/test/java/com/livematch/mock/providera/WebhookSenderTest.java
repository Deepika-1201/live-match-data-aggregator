package com.livematch.mock.providera;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import com.livematch.mock.providera.DeliveryResult.Outcome;
import com.livematch.mock.providera.scenario.PushEvent;
import com.livematch.mock.providera.support.RecordingWebhook;
import com.livematch.mock.providera.support.RecordingWebhook.Received;
import com.livematch.mock.providera.support.TestSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** At-least-once delivery: what is sent, what is retried and what is not. */
class WebhookSenderTest {

    private static final int MAX_ATTEMPTS = 3;

    private RecordingWebhook webhook;
    private WebhookSender sender;

    @BeforeEach
    void startWebhook() {
        webhook = RecordingWebhook.start();
        sender = new WebhookSender(TestSetup.properties(webhook.url(), "worked-example", MAX_ATTEMPTS), TestSetup.JSON);
    }

    @AfterEach
    void stopWebhook() {
        webhook.close();
    }

    @Test
    void anEventIsPostedAsJsonWithTheFieldNamesOfTheAssignment() {
        DeliveryResult result = sender.deliver(event("d-1042"));

        assertThat(result.outcome()).isEqualTo(Outcome.ACKNOWLEDGED);
        assertThat(result.attempts()).isEqualTo(1);
        assertThat(result.status()).isEqualTo(200);

        Received request = webhook.received().get(0);
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.contentType()).isEqualTo("application/json");
        String body = request.body();
        assertThat(JsonPath.<String>read(body, "$.provider")).isEqualTo("provider-a");
        assertThat(JsonPath.<String>read(body, "$.deliveryId")).isEqualTo("d-1042");
        assertThat(JsonPath.<String>read(body, "$.occurredAt")).isEqualTo("2026-10-22T14:03:11.000Z");
        assertThat(JsonPath.<String>read(body, "$.providerMatchId")).isEqualTo("a-match-1001");
        assertThat(JsonPath.<Integer>read(body, "$.snapshot.sequence")).isEqualTo(42);
        assertThat(JsonPath.<Integer>read(body, "$.snapshot.revision")).isEqualTo(1);
        assertThat(JsonPath.<String>read(body, "$.snapshot.status")).isEqualTo("live");
        assertThat(JsonPath.<Integer>read(body, "$.snapshot.innings")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(body, "$.snapshot.runs")).isEqualTo(98);
        assertThat(JsonPath.<Integer>read(body, "$.snapshot.wickets")).isEqualTo(2);
        assertThat(JsonPath.<String>read(body, "$.snapshot.overs")).isEqualTo("12.4");
        assertThat(JsonPath.<String>read(body, "$.commentary.ballId")).isEqualTo("inn1-12.4");
        assertThat(JsonPath.<Integer>read(body, "$.commentary.sequence")).isEqualTo(42);
        assertThat(JsonPath.<Integer>read(body, "$.commentary.revision")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(body, "$.commentary.innings")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(body, "$.commentary.over")).isEqualTo(12);
        assertThat(JsonPath.<Integer>read(body, "$.commentary.ball")).isEqualTo(4);
        assertThat(JsonPath.<String>read(body, "$.commentary.text"))
                .isEqualTo("Full and straight, driven to long-on for four.");
    }

    @Test
    void anAbsentSnapshotOrCommentaryIsLeftOutOfTheJson() {
        PushEvent statusChange = new PushEvent("provider-a", "d-1", "2026-10-22T14:00:00.000Z", "a-match-1001",
                new PushEvent.Snapshot(1, 1, "innings_break", 1, 98, 2, "20.0"), null);
        PushEvent correction = new PushEvent("provider-a", "d-2", "2026-10-22T14:00:00.000Z", "a-match-1001",
                null, new PushEvent.Commentary("inn1-12.4", 42, 2, 1, 12, 4, "corrected"));

        sender.deliver(statusChange);
        sender.deliver(correction);

        assertThat(webhook.received().get(0).body()).contains("\"snapshot\"").doesNotContain("commentary");
        assertThat(webhook.received().get(1).body()).contains("\"commentary\"").doesNotContain("snapshot");
    }

    @Test
    void aServerErrorIsRetriedWithTheSameDeliveryIdAndTheSameBody() {
        webhook.answerNextWith(503, 500);

        DeliveryResult result = sender.deliver(event("d-1"));

        assertThat(result.outcome()).isEqualTo(Outcome.ACKNOWLEDGED);
        assertThat(result.attempts()).isEqualTo(3);
        List<Received> requests = webhook.received();
        assertThat(requests).hasSize(3);
        assertThat(webhook.receivedDeliveryIds()).containsExactly("d-1", "d-1", "d-1");
        assertThat(requests.get(1).body()).isEqualTo(requests.get(0).body());
        assertThat(requests.get(2).body()).isEqualTo(requests.get(0).body());
    }

    @Test
    void tooManyRequestsAndRequestTimeoutAreRetriedToo() {
        webhook.answerNextWith(429, 408);

        DeliveryResult result = sender.deliver(event("d-1"));

        assertThat(result.outcome()).isEqualTo(Outcome.ACKNOWLEDGED);
        assertThat(result.attempts()).isEqualTo(3);
    }

    @Test
    void aClientErrorIsNotRetriedBecauseTheSameEventWouldBeRejectedAgain() {
        webhook.answerNextWith(400);

        DeliveryResult result = sender.deliver(event("d-1"));

        assertThat(result.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(result.attempts()).isEqualTo(1);
        assertThat(result.status()).isEqualTo(400);
        assertThat(webhook.received()).hasSize(1);
    }

    @Test
    void theSenderGivesUpAfterTheConfiguredNumberOfAttempts() {
        webhook.answerNextWith(503, 503, 503, 503, 503);

        DeliveryResult result = sender.deliver(event("d-1"));

        assertThat(result.outcome()).isEqualTo(Outcome.GAVE_UP);
        assertThat(result.attempts()).isEqualTo(MAX_ATTEMPTS);
        assertThat(result.failure()).isEqualTo("HTTP 503");
        assertThat(webhook.received()).hasSize(MAX_ATTEMPTS);
    }

    @Test
    void aWebhookThatIsNotRunningIsRetriedAndThenGivenUpOn() throws IOException {
        URI nothingListensHere;
        try (ServerSocket socket = new ServerSocket(0)) {
            nothingListensHere = URI.create("http://localhost:" + socket.getLocalPort() + "/webhooks/provider-a");
        }
        WebhookSender unreachable = new WebhookSender(
                TestSetup.properties(nothingListensHere, "worked-example", MAX_ATTEMPTS), TestSetup.JSON);

        DeliveryResult result = unreachable.deliver(event("d-1"));

        assertThat(result.outcome()).isEqualTo(Outcome.GAVE_UP);
        assertThat(result.attempts()).isEqualTo(MAX_ATTEMPTS);
        assertThat(result.status()).isNull();
        assertThat(result.failure()).isEqualTo("ConnectException");
    }

    /** The representative event from the assignment. */
    private static PushEvent event(String deliveryId) {
        return new PushEvent(
                "provider-a",
                deliveryId,
                "2026-10-22T14:03:11.000Z",
                "a-match-1001",
                new PushEvent.Snapshot(42, 1, "live", 1, 98, 2, "12.4"),
                new PushEvent.Commentary("inn1-12.4", 42, 1, 1, 12, 4, "Full and straight, driven to long-on for four."));
    }
}
