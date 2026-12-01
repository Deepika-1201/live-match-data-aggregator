package com.livematch.aggregator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The aggregation service: one process that receives Provider A webhooks, polls Provider B,
 * stores what both send in SQLite and serves the client read API.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AggregatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AggregatorApplication.class, args);
    }
}
