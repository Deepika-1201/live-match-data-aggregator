package com.livematch.mock.providerb;

import com.livematch.mock.providerb.scenario.ScenarioLoader;
import com.livematch.mock.providerb.timeline.FrameCursor;
import com.livematch.mock.providerb.timeline.Timeline;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Loads the configured scenario once at startup. A broken scenario stops the application. */
@Configuration(proxyBeanMethods = false)
public class TimelineConfig {

    @Bean
    public Timeline timeline(MockProviderBProperties properties, ScenarioLoader loader) {
        return Timeline.from(loader.load(properties.scenario()));
    }

    @Bean
    public FrameCursor frameCursor(Timeline timeline) {
        return new FrameCursor(timeline);
    }
}
