package com.livematch.mock.providera;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.livematch.mock.providera.support.RecordingWebhook;
import com.livematch.mock.providera.support.TestSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A whole scenario run against a real local webhook. */
class ScenarioRunnerTest {

    private RecordingWebhook webhook;

    @BeforeEach
    void startWebhook() {
        webhook = RecordingWebhook.start();
    }

    @AfterEach
    void stopWebhook() {
        webhook.close();
    }

    @Test
    void theWorkedExampleIsDeliveredInTheScriptedOrderAndExitsWithZero() {
        ScenarioRunner runner = runnerFor("worked-example");

        runner.run(null);

        // Arrival order, including the repeated d2 and d4 overtaking d3.
        assertThat(webhook.receivedDeliveryIds()).containsExactly("d1", "d2", "d2", "d4", "d3", "d5");
        // The repeated delivery is the same body, byte for byte.
        assertThat(webhook.received().get(2).body()).isEqualTo(webhook.received().get(1).body());
        assertThat(JsonPath.<Integer>read(webhook.received().get(5).body(), "$.commentary.revision")).isEqualTo(2);
        assertThat(runner.getExitCode()).isZero();
    }

    @Test
    void twoRunsOfTheSameScenarioSendExactlyTheSameRequests() {
        runnerFor("full-match").run(null);
        var firstRun = webhook.received();
        webhook.close();
        webhook = RecordingWebhook.start();

        runnerFor("full-match").run(null);

        assertThat(webhook.received()).hasSize(20);
        assertThat(webhook.received()).isEqualTo(firstRun);
    }

    @Test
    void aDeliveryThatIsNotAcknowledgedDoesNotStopTheRunButMakesItExitWithOne() {
        webhook.answerNextWith(200, 400);
        ScenarioRunner runner = runnerFor("worked-example");

        runner.run(null);

        // The rejected second delivery was not retried, and the remaining steps were still sent.
        assertThat(webhook.receivedDeliveryIds()).containsExactly("d1", "d2", "d2", "d4", "d3", "d5");
        assertThat(runner.getExitCode()).isEqualTo(1);
    }

    @Test
    void aTemporaryFailureIsRetriedAndTheRunStillExitsWithZero() {
        webhook.answerNextWith(503);
        ScenarioRunner runner = runnerFor("worked-example");

        runner.run(null);

        // d1 was sent twice: the failed attempt and its retry.
        assertThat(webhook.receivedDeliveryIds()).containsExactly("d1", "d1", "d2", "d2", "d4", "d3", "d5");
        assertThat(runner.getExitCode()).isZero();
    }

    private ScenarioRunner runnerFor(String scenario) {
        MockProviderAProperties properties = TestSetup.properties(webhook.url(), scenario, 3);
        return new ScenarioRunner(
                properties, TestSetup.scenarioLoader(), new WebhookSender(properties, TestSetup.JSON), TestSetup.JSON);
    }
}
