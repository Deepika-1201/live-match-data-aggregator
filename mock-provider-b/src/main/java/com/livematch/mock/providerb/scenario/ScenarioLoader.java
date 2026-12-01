package com.livematch.mock.providerb.scenario;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Reads a scenario from {@code scenarios/<name>.json} on the classpath and validates its fields. */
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
        return scenario;
    }
}
