package com.livematch.mock.providera.scenario;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Reads a scenario from {@code scenarios/<name>.json} on the classpath and validates it. */
@Component
public class ScenarioLoader {

    private final JsonMapper json;
    private final Validator validator;

    public ScenarioLoader(JsonMapper json, Validator validator) {
        this.json = json;
        this.validator = validator;
    }

    public Scenario load(String name) {
        ClassPathResource resource = new ClassPathResource("scenarios/" + name + ".json");
        if (!resource.exists()) {
            throw new IllegalArgumentException("Unknown scenario '%s': no file scenarios/%s.json".formatted(name, name));
        }
        Scenario scenario;
        try (InputStream in = resource.getInputStream()) {
            scenario = json.readValue(in, Scenario.class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read scenario '%s'".formatted(name), e);
        }

        Set<ConstraintViolation<Scenario>> violations = validator.validate(scenario);
        if (!violations.isEmpty()) {
            ConstraintViolation<Scenario> first = violations.iterator().next();
            throw new IllegalArgumentException("Scenario '%s' is invalid: %s %s"
                    .formatted(name, first.getPropertyPath(), first.getMessage()));
        }
        for (Scenario.Step step : scenario.steps()) {
            if (step.event().snapshot() == null && step.event().commentary() == null) {
                throw new IllegalArgumentException("Scenario '%s' is invalid: delivery '%s' carries neither a snapshot nor commentary"
                        .formatted(name, step.event().deliveryId()));
            }
        }
        return scenario;
    }
}
