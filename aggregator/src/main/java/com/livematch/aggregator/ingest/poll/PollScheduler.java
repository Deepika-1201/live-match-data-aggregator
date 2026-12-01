package com.livematch.aggregator.ingest.poll;

import com.livematch.aggregator.config.AggregatorProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Runs the poller in the background once the application is ready.
 *
 * <p>Fixed delay, not fixed rate: the next cycle starts one interval after the previous one
 * finished, so cycles never overlap, even when the provider is slow.
 */
@Component
public class PollScheduler {

    private static final Logger log = LoggerFactory.getLogger(PollScheduler.class);

    private final TaskScheduler scheduler;
    private final ProviderBPoller poller;
    private final AggregatorProperties.ProviderB providerB;

    public PollScheduler(TaskScheduler scheduler, ProviderBPoller poller, AggregatorProperties properties) {
        this.scheduler = scheduler;
        this.poller = poller;
        this.providerB = properties.providerB();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!providerB.poll().enabled()) {
            log.info("Provider B polling is disabled");
            return;
        }
        scheduler.scheduleWithFixedDelay(poller::pollAll, providerB.poll().interval());
        log.info("Polling Provider B at {} every {} ms", providerB.baseUrl(), providerB.poll().interval().toMillis());
    }
}
