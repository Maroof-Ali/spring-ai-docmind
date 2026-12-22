package org.example.docmind.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the HTTP settings of our Gemini client. No call to Gemini. */
class GeminiClientConfigTest {

    @Test
    void usesV1betaTimeoutAndNoSdkRetry() {
        var options = GeminiClientConfig.httpOptions(Duration.ofSeconds(60));

        assertThat(options.apiVersion()).hasValue("v1beta");
        assertThat(options.timeout()).hasValue(60_000);
        assertThat(options.retryOptions()).isPresent();
        assertThat(options.retryOptions().get().attempts()).hasValue(1);
    }
}
