package com.livematch.mock.providera;

import java.util.List;
import java.util.Map;

import com.livematch.mock.providera.scenario.PushEvent;
import com.livematch.mock.providera.scenario.Scenario;
import com.livematch.mock.providera.scenario.Scenario.Step;
import com.livematch.mock.providera.scenario.ScenarioLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plays the configured scenario: delivers every step in the scripted order, one after the
 * other, and reports what the webhook answered. Nothing here is random or time-dependent, so
 * the same scenario produces the same sequence of deliveries on every run.
 */
@Component
public class ScenarioRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunner.class);

    private final MockProviderAProperties properties;
    private final ScenarioLoader loader;
    private final WebhookSender sender;
    private final JsonMapper json;

    private int exitCode;

    public ScenarioRunner(MockProviderAProperties properties, ScenarioLoader loader, WebhookSender sender, JsonMapper json) {
        this.properties = properties;
        this.loader = loader;
        this.sender = sender;
        this.json = json;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        Scenario scenario = loader.load(properties.scenario());
        List<Step> steps = scenario.steps();

        log.info("Scenario '{}': {}", scenario.name(), scenario.description());
        log.info("Webhook:  {}", properties.webhookUrl());
        log.info("");

        int notAcknowledged = 0;
        for (int index = 0; index < steps.size(); index++) {
            if (index > 0 && !pauseBetweenSteps()) {
                notAcknowledged += steps.size() - index;
                break;
            }
            Step step = steps.get(index);
            log.info("[{}/{}] {}", "%2d".formatted(index + 1), steps.size(), step.note());
            log.info("        sent      {}", describe(step.event()));

            DeliveryResult result = sender.deliver(step.event());

            log.info("        answered  {}", describe(result));
            if (!result.acknowledged()) {
                notAcknowledged++;
            }
        }

        log.info("");
        log.info("Done: {} deliveries, {} acknowledged, {} not acknowledged.",
                steps.size(), steps.size() - notAcknowledged, notAcknowledged);
        exitCode = notAcknowledged == 0 ? 0 : 1;
    }

    /** 0 when every delivery was acknowledged, 1 otherwise. */
    @Override
    public int getExitCode() {
        return exitCode;
    }

    private static String describe(PushEvent event) {
        StringBuilder text = new StringBuilder("deliveryId=").append(event.deliveryId());
        PushEvent.Snapshot snapshot = event.snapshot();
        if (snapshot != null) {
            text.append("  snapshot (%d,%d) %s %d/%d in %s".formatted(
                    snapshot.sequence(), snapshot.revision(), snapshot.status(),
                    snapshot.runs(), snapshot.wickets(), snapshot.overs()));
        }
        PushEvent.Commentary commentary = event.commentary();
        if (commentary != null) {
            text.append("  ball %s seq %d rev %d".formatted(
                    commentary.ballId(), commentary.sequence(), commentary.revision()));
        }
        return text.toString();
    }

    private String describe(DeliveryResult result) {
        String attempts = result.attempts() == 1 ? "" : "  (after %d attempts)".formatted(result.attempts());
        return switch (result.outcome()) {
            case ACKNOWLEDGED -> "HTTP %d  %s%s".formatted(result.status(), summarise(result.responseBody()), attempts);
            case REJECTED -> "HTTP %d  rejected, not retried: %s".formatted(result.status(), result.responseBody());
            case GAVE_UP -> "no acknowledgement after %d attempt(s): %s".formatted(result.attempts(), result.failure());
        };
    }

    /** Shows the interesting fields of the webhook's answer, or the raw body when it has another shape. */
    private String summarise(String responseBody) {
        try {
            Map<?, ?> ack = json.readValue(responseBody, Map.class);
            if (ack == null || !ack.containsKey("result")) {
                return String.valueOf(responseBody);
            }
            StringBuilder text = new StringBuilder(String.valueOf(ack.get("result")));
            if (ack.containsKey("snapshot")) {
                text.append("  snapshot=").append(ack.get("snapshot"));
            }
            if (ack.containsKey("commentary")) {
                text.append("  commentary=").append(ack.get("commentary"));
            }
            return text.toString();
        } catch (JacksonException e) {
            return String.valueOf(responseBody);
        }
    }

    private boolean pauseBetweenSteps() {
        try {
            Thread.sleep(properties.stepDelay().toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
