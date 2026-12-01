package com.livematch.mock.providerb;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Mock of the polled provider. It serves {@code GET /provider/matches/{id}/score} and
 * {@code GET /provider/matches/{id}/commentary} from a scripted timeline, so the match evolves
 * the same way on every run.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class MockProviderBApplication {

    public static void main(String[] args) {
        SpringApplication.run(MockProviderBApplication.class, args);
    }
}
