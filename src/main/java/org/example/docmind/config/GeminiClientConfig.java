package org.example.docmind.config;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Our own Google GenAI {@link Client}, replacing the auto-configured one
 * (Spring AI only creates its Client if there is no Client bean yet).
 *
 * Why: the SDK default has no short timeout and its own hidden retry (5 tries, waits up to 60s,
 * also on 429). One busy-model request took about 6 minutes in phase 2. Here we:
 * - stop each request after docmind.gemini.timeout (60s), so a slow call becomes a timeout error;
 * - turn the SDK retry off, so {@code chat.ResilientChat} is the only retry and it is logged;
 * - keep API version v1beta (the SDK default v1 rejects function calling and JSON output).
 */
@Configuration(proxyBeanMethods = false)
public class GeminiClientConfig {

    static final String API_VERSION = "v1beta";

    @Bean
    Client googleGenAiClient(@Value("${spring.ai.google.genai.api-key}") String apiKey,
                             @Value("${docmind.gemini.timeout:60s}") Duration timeout) {
        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(httpOptions(timeout))
                .build();
    }

    static HttpOptions httpOptions(Duration timeout) {
        return HttpOptions.builder()
                .apiVersion(API_VERSION)
                .timeout(Math.toIntExact(timeout.toMillis()))
                // attempts = 1 means "try once, never retry inside the SDK"
                .retryOptions(HttpRetryOptions.builder().attempts(1))
                .build();
    }
}
