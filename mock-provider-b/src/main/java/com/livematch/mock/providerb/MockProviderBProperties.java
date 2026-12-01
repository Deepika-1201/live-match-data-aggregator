package com.livematch.mock.providerb;

import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param scenario     name of the timeline to play; resolves to {@code scenarios/<name>.json}
 * @param mode         how the timeline moves forward
 * @param stepInterval in {@code auto} mode, how long each frame is served before the next one
 */
@Validated
@ConfigurationProperties(prefix = "mock-provider-b")
public record MockProviderBProperties(
        @NotBlank String scenario,
        @NotNull Mode mode,
        @NotNull Duration stepInterval) {

    public enum Mode {

        /** The match evolves on its own: one frame every {@code stepInterval}. */
        AUTO,

        /** The match moves only when told to through {@code POST /control/advance}. */
        MANUAL
    }
}
