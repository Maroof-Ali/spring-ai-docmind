package org.example.docmind.chat;

import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.ModelProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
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

    /** Any kind of answer (text, a record, a list...) and the model that produced it. */
    public record Answer<T>(T value, String model) {
    }

    /**
     * Text answer.
     *
     * @param choice      LITE or FLASH
     * @param temperature null to keep the model's default
     * @param prompt      adds the messages, e.g. {@code p -> p.user("Hi")}
     */
    public Result send(ModelChoice choice, Double temperature, UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        Answer<String> answer = call(choice, temperature, prompt, ChatClient.CallResponseSpec::content);
        return new Result(answer.value(), answer.model());
    }

    /**
     * Any answer type, with the same retry and fallback rules.
     *
     * @param read turns the response into the value you want, e.g.
     *             {@code r -> r.entity(DocSummary.class)} or {@code ChatClient.CallResponseSpec::content}
     */
    public <T> Answer<T> call(ModelChoice choice, Double temperature,
                              UnaryOperator<ChatClient.ChatClientRequestSpec> prompt,
                              Function<ChatClient.CallResponseSpec, T> read) {
        String model = choice.modelName(properties.models());
        try {
            return new Answer<>(callWithRetry(model, temperature, prompt, read), model);
        } catch (RuntimeException ex) {
            if (choice == ModelChoice.FLASH && aiFailures.isTemporary(ex)) {
                String lite = properties.models().lite();
                log.warn("{} is still busy after {} tries, fell back to {}", model, properties.retry().maxAttempts(), lite);
                return new Answer<>(callWithRetry(lite, temperature, prompt, read), lite);
            }
            throw ex;
        }
    }

    /**
     * Streams the answer piece by piece.
     * Retries busy/timeout errors only before the first piece arrives: after that, a retry
     * would send the same text twice. No flash -> lite fallback here, to keep it simple.
     */
    public Flux<String> stream(ModelChoice choice, UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        String model = choice.modelName(properties.models());
        int maxAttempts = Math.max(1, properties.retry().maxAttempts());

        return Flux.defer(() -> {
            var started = new AtomicBoolean(false);
            // Flux.defer: build a new request on every retry (and catch errors thrown while building it)
            return Flux.defer(() -> prompt.apply(chatClient.prompt())
                            .options(ChatOptions.builder().model(model))
                            .stream()
                            .content())
                    .doOnNext(piece -> started.set(true))
                    .retryWhen(Retry.backoff(maxAttempts - 1, properties.retry().firstDelay())
                            .jitter(0.0)
                            .filter(ex -> !started.get() && aiFailures.isTemporary(ex))
                            .doBeforeRetry(signal -> log.warn("{} failed temporarily before the first chunk, try {} of {}",
                                    model, signal.totalRetries() + 1, maxAttempts))
                            .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
        })
                // Both lines are needed for real streaming in Spring MVC (measured in phase 3):
                // 1. The Gemini stream is read with blocking calls. subscribeOn moves that work off the
                //    web request thread (boundedElastic is Reactor's pool for blocking work). Without it,
                //    the whole answer arrived at once.
                // 2. Spring MVC asks for one item at a time, and the Gemini source only reads the next piece
                //    when asked. onBackpressureBuffer asks the source for everything and keeps the pieces
                //    until Spring MVC wants them. Without it, the first chunk came early, the rest at the end.
                .subscribeOn(Schedulers.boundedElastic())
                .onBackpressureBuffer();
    }

    private <T> T callWithRetry(String model, Double temperature,
                                UnaryOperator<ChatClient.ChatClientRequestSpec> prompt,
                                Function<ChatClient.CallResponseSpec, T> read) {
        int maxAttempts = Math.max(1, properties.retry().maxAttempts());
        Duration delay = properties.retry().firstDelay();

        for (int attempt = 1; ; attempt++) {
            try {
                // Request options: only what we set here changes; everything else
                // (e.g. max-output-tokens from application.yaml) keeps the default.
                var options = ChatOptions.builder().model(model).temperature(temperature);
                return read.apply(prompt.apply(chatClient.prompt())
                        .options(options)
                        .call());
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
