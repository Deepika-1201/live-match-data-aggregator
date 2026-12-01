package com.livematch.mock.providera;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Mock of the push provider. It plays one scripted scenario, POSTing each webhook event to the
 * configured URL in the scripted order, and then exits: with code 0 when every delivery was
 * acknowledged, with code 1 otherwise.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MockProviderAApplication {

    public static void main(String[] args) {
        // SpringApplication.exit asks ScenarioRunner for the exit code.
        System.exit(SpringApplication.exit(SpringApplication.run(MockProviderAApplication.class, args)));
    }
}
