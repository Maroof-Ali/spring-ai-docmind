package org.example.docmind.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * DocMind's own settings under "docmind." in application.yaml.
 *
 * @param models model names, so code never hard-codes them
 * @param retry  how often to retry when the model is busy (HTTP 503)
 */
@ConfigurationProperties(prefix = "docmind")
public record ModelProperties(Models models, Retry retry) {

    /** @param lite the cheap default model; @param flash the stronger model, often busy on the free tier */
    public record Models(String lite, String flash) {
    }

    /** @param maxAttempts total tries per model; @param firstDelay wait before the 2nd try, doubled each time */
    public record Retry(int maxAttempts, Duration firstDelay) {
    }
}
