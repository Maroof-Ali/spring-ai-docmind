package org.example.docmind.chat;

import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.ModelProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Retry and fallback as an advisor, placed right before the model call.
 *
 * An advisor is a step in the ChatClient chain: each one can change the request, call the next step,
 * and look at the response. Memory (phase 6), RAG (phase 9) and tools (phase 7) are advisors too.
 *
 * Why here and not around the whole ChatClient call? The memory advisor stores the user message
 * before the model call. Retrying the whole call stored it twice. Inside the chain, only the
 * model call is repeated: every advisor before this one runs once.
 *
 * Rules:
 * - Busy (503) or timeout: retry up to maxAttempts, waiting firstDelay, then 2x, ...
 * - 429 or bad key: no retry (only wastes quota).
 * - Flash still busy after all tries: switch to lite and try again (logged).
 * - Streaming: retry only before the first chunk.
 */
@Component
public class RetryAdvisor implements CallAdvisor, StreamAdvisor {

    /** Request context key: an AtomicReference<String> that receives the model that really answered. */
    public static final String USED_MODEL = "docmind.usedModel";

    private static final Logger log = LoggerFactory.getLogger(RetryAdvisor.class);

    private final AiFailureResolver aiFailures;
    private final ModelProperties properties;

    public RetryAdvisor(AiFailureResolver aiFailures, ModelProperties properties) {
        this.aiFailures = aiFailures;
        this.properties = properties;
    }

    @Override
    public String getName() {
        return "DocMindRetryAdvisor";
    }

    /** Just before ChatModelCallAdvisor (Integer.MAX_VALUE), the step that calls the model. */
    @Override
    public int getOrder() {
        return Integer.MAX_VALUE - 1000;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String model = modelOf(request);
        record(request, model);
        try {
            return callWithRetry(request, chain, model);
        } catch (RuntimeException ex) {
            String lite = properties.models().lite();
            if (model.equals(properties.models().flash()) && aiFailures.isTemporary(ex)) {
                log.warn("{} is still busy after {} tries, fell back to {}", model, maxAttempts(), lite);
                record(request, lite);
                return callWithRetry(withModel(request, lite), chain, lite);
            }
            throw ex;
        }
    }

    private ChatClientResponse callWithRetry(ChatClientRequest request, CallAdvisorChain chain, String model) {
        Duration delay = properties.retry().firstDelay();
        for (int attempt = 1; ; attempt++) {
            try {
                // copy(this): a fresh chain that continues after this advisor, so it can run again
                return chain.copy(this).nextCall(request);
            } catch (RuntimeException ex) {
                if (attempt >= maxAttempts() || !aiFailures.isTemporary(ex)) {
                    throw ex;
                }
                log.warn("{} failed temporarily (busy or timeout), try {} of {}, waiting {} ms",
                        model, attempt, maxAttempts(), delay.toMillis());
                sleep(delay);
                delay = delay.multipliedBy(2);
            }
        }
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        String model = modelOf(request);
        record(request, model);
        return Flux.defer(() -> {
            var started = new AtomicBoolean(false);
            return Flux.defer(() -> chain.copy(this).nextStream(request))
                    .doOnNext(response -> started.set(true))
                    .retryWhen(Retry.backoff(maxAttempts() - 1, properties.retry().firstDelay())
                            .jitter(0.0)
                            .filter(ex -> !started.get() && aiFailures.isTemporary(ex))
                            .doBeforeRetry(signal -> log.warn("{} failed temporarily before the first chunk, try {} of {}",
                                    model, signal.totalRetries() + 1, maxAttempts()))
                            .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
        });
    }

    private int maxAttempts() {
        return Math.max(1, properties.retry().maxAttempts());
    }

    private String modelOf(ChatClientRequest request) {
        var options = request.prompt().getOptions();
        return options != null && options.getModel() != null ? options.getModel() : properties.models().lite();
    }

    /** Same request, other model. */
    private static ChatClientRequest withModel(ChatClientRequest request, String model) {
        Prompt prompt = request.prompt();
        var options = prompt.getOptions().mutate().model(model).build();
        return request.mutate().prompt(new Prompt(prompt.getInstructions(), options)).build();
    }

    @SuppressWarnings("unchecked")
    private static void record(ChatClientRequest request, String model) {
        if (request.context().get(USED_MODEL) instanceof AtomicReference<?> ref) {
            ((AtomicReference<String>) ref).set(model);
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
