package org.example.docmind.chat;

import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.ModelProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.function.UnaryOperator;

/**
 * Sends a prompt to the model, with retry and fallback for the free tier.
 *
 * - Busy model (HTTP 503) or timeout: retry up to maxAttempts times, waiting longer each time.
 * - Rate limit (429) or bad key: no retry (it would only waste quota), the error goes to the client.
 * - FLASH still busy after all retries: try LITE once more (with its own retries) and log it.
 *
 * Hard limit: at most 2 x maxAttempts calls per request.
 *
 * The SDK's own hidden retry is turned off in config/GeminiClientConfig, so this is the only retry.
 *
 * Why not spring.ai.retry.*? Spring AI's retry only catches TransientAiException, but the Gemini
 * model throws its own SDK errors, so a 503 would never be retried.
 */
@Service
public class ResilientChat {

    private static final Logger log = LoggerFactory.getLogger(ResilientChat.class);

    /** The answer and the model that really produced it (it can differ after a fallback). */
    public record Result(String answer, String model) {
    }

    private final ChatClient chatClient;
    private final AiFailureResolver aiFailures;
    private final ModelProperties properties;

    public ResilientChat(ChatClient chatClient, AiFailureResolver aiFailures, ModelProperties properties) {
        this.chatClient = chatClient;
        this.aiFailures = aiFailures;
        this.properties = properties;
    }

    /**
     * @param choice      LITE or FLASH
     * @param temperature null to keep the model's default
     * @param prompt      adds the messages, e.g. {@code p -> p.user("Hi")}
     */
    public Result send(ModelChoice choice, Double temperature, UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        String model = choice.modelName(properties.models());
        try {
            return new Result(callWithRetry(model, temperature, prompt), model);
        } catch (RuntimeException ex) {
            if (choice == ModelChoice.FLASH && aiFailures.isTemporary(ex)) {
                String lite = properties.models().lite();
                log.warn("{} is still busy after {} tries, fell back to {}", model, properties.retry().maxAttempts(), lite);
                return new Result(callWithRetry(lite, temperature, prompt), lite);
            }
            throw ex;
        }
    }

    private String callWithRetry(String model, Double temperature, UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        int maxAttempts = Math.max(1, properties.retry().maxAttempts());
        Duration delay = properties.retry().firstDelay();

        for (int attempt = 1; ; attempt++) {
            try {
                // Request options: only what we set here changes; everything else
                // (e.g. max-output-tokens from application.yaml) keeps the default.
                var options = ChatOptions.builder().model(model).temperature(temperature);
                return prompt.apply(chatClient.prompt())
                        .options(options)
                        .call()
                        .content();
            } catch (RuntimeException ex) {
                if (attempt >= maxAttempts || !aiFailures.isTemporary(ex)) {
                    throw ex;
                }
                log.warn("{} failed temporarily (busy or timeout), try {} of {}, waiting {} ms", model, attempt, maxAttempts, delay.toMillis());
                sleep(delay);
                delay = delay.multipliedBy(2);
            }
        }
    }

    private static void sleep(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry", e);
        }
    }
}
