package com.livematch.mock.providera;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import com.livematch.mock.providera.DeliveryResult.Outcome;
import com.livematch.mock.providera.scenario.PushEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers one event to the webhook the way a real push provider does: at least once.
 *
 * <p>A delivery counts as done only on a 2xx answer. A 5xx answer, a timeout or a connection
 * error means the outcome is unknown, so the same body with the same {@code deliveryId} is sent
 * again after a pause. That is safe because the receiver ignores a {@code deliveryId} it has
 * already stored. A 4xx answer means the event itself is unacceptable, so it is not retried.
 */
@Component
public class WebhookSender {

    private static final Logger log = LoggerFactory.getLogger(WebhookSender.class);

    private final MockProviderAProperties properties;
    private final JsonMapper json;
    private final HttpClient http;

    public WebhookSender(MockProviderAProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.requestTimeout())
                .build();
    }

    public DeliveryResult deliver(PushEvent event) {
        // Serialised once: every attempt sends exactly the same bytes.
        String body = json.writeValueAsString(event);
        HttpRequest request = HttpRequest.newBuilder(properties.webhookUrl())
                .timeout(properties.requestTimeout())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        int maxAttempts = properties.retry().maxAttempts();
        String failure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return new DeliveryResult(Outcome.ACKNOWLEDGED, attempt, status, response.body(), null);
                }
                if (!worthRetrying(status)) {
                    return new DeliveryResult(Outcome.REJECTED, attempt, status, response.body(), "HTTP " + status);
                }
                failure = "HTTP " + status;
            } catch (IOException e) {
                failure = e.getClass().getSimpleName();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new DeliveryResult(Outcome.GAVE_UP, attempt, null, null, "interrupted");
            }

            if (attempt < maxAttempts) {
                log.info("        attempt {} of {} for {} failed ({}), retrying the same deliveryId in {} ms",
                        attempt, maxAttempts, event.deliveryId(), failure, properties.retry().backoff().toMillis());
                if (!pause()) {
                    return new DeliveryResult(Outcome.GAVE_UP, attempt, null, null, "interrupted");
                }
            }
        }
        return new DeliveryResult(Outcome.GAVE_UP, maxAttempts, null, null, failure);
    }

    /** Server errors, and the two 4xx codes that ask the client to try again later. */
    private static boolean worthRetrying(int status) {
        return status >= 500 || status == 408 || status == 429;
    }

    private boolean pause() {
        try {
            Thread.sleep(properties.retry().backoff().toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
