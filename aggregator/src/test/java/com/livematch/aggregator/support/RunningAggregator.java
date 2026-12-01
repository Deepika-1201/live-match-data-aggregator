package com.livematch.aggregator.support;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.livematch.aggregator.AggregatorApplication;
import com.livematch.aggregator.ingest.poll.ProviderBPoller;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Starts and stops a complete aggregator process-equivalent inside a test: its own application
 * context, its own HTTP port, and the database file the test chooses. Starting a second one on
 * the same file is how a test restarts the service.
 */
public final class RunningAggregator implements AutoCloseable {

    private final ConfigurableApplicationContext context;
    private final ApiClient api;

    private RunningAggregator(ConfigurableApplicationContext context) {
        this.context = context;
        this.api = new ApiClient(context.getEnvironment().getRequiredProperty("local.server.port", Integer.class));
    }

    /**
     * @param extraArguments further {@code --key=value} command line arguments, which override
     *                       {@code application.yml}
     */
    public static RunningAggregator start(Path databaseFile, String providerBBaseUrl, String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of(
                "--server.port=0",
                "--aggregator.database.path=" + databaseFile,
                "--aggregator.provider-b.base-url=" + providerBBaseUrl,
                "--aggregator.provider-b.request-timeout=1s",
                // Polls are triggered by the test, see pollProviderB().
                "--aggregator.provider-b.poll.enabled=false"));
        arguments.addAll(List.of(extraArguments));
        return new RunningAggregator(SpringApplication.run(AggregatorApplication.class, arguments.toArray(String[]::new)));
    }

    public ApiClient api() {
        return api;
    }

    public ApiResponse push(PushEvent event) {
        return api.postJson("/webhooks/provider-a", event.json());
    }

    /** Runs one poll cycle against Provider B. */
    public void pollProviderB() {
        context.getBean(ProviderBPoller.class).pollAll();
    }

    /** Stops the application and closes the database, as a normal shutdown would. */
    @Override
    public void close() {
        context.close();
    }
}
