package com.livematch.mock.providera;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param webhookUrl     where to POST the events: the aggregator's webhook
 * @param scenario       name of the scenario to play; resolves to {@code scenarios/<name>.json}
 * @param stepDelay      pause between two steps, only so that a person can follow the output
 * @param requestTimeout how long to wait for the webhook to answer one request
 */
@Validated
@ConfigurationProperties(prefix = "mock-provider-a")
public record MockProviderAProperties(
        @NotNull URI webhookUrl,
        @NotBlank String scenario,
        @NotNull Duration stepDelay,
        @NotNull Duration requestTimeout,
        @NotNull @Valid Retry retry) {

    /**
     * How a delivery that was not acknowledged is retried. A retry always re-sends the same
     * body with the same {@code deliveryId}.
     *
     * @param maxAttempts total attempts for one delivery, the first one included
     * @param backoff     pause before each retry
     */
    public record Retry(@Min(1) int maxAttempts, @NotNull Duration backoff) {
    }
}
