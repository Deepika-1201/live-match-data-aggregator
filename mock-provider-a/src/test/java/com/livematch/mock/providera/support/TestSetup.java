package com.livematch.mock.providera.support;

import java.net.URI;
import java.time.Duration;

import com.livematch.mock.providera.MockProviderAProperties;
import com.livematch.mock.providera.MockProviderAProperties.Retry;
import com.livematch.mock.providera.scenario.ScenarioLoader;
import jakarta.validation.Validation;
import tools.jackson.databind.json.JsonMapper;

/** Builds the generator's parts by hand, so the tests need no application context. */
public final class TestSetup {

    public static final JsonMapper JSON = JsonMapper.builder().build();

    private TestSetup() {
    }

    public static ScenarioLoader scenarioLoader() {
        return new ScenarioLoader(JSON, Validation.buildDefaultValidatorFactory().getValidator());
    }

    /** No pause between steps and almost none between retries: tests should not wait. */
    public static MockProviderAProperties properties(URI webhookUrl, String scenario, int maxAttempts) {
        return new MockProviderAProperties(
                webhookUrl,
                scenario,
                Duration.ZERO,
                Duration.ofSeconds(5),
                new Retry(maxAttempts, Duration.ofMillis(1)));
    }
}
