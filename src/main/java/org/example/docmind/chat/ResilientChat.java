package org.example.docmind.chat;

import org.example.docmind.config.ModelProperties;
import org.example.docmind.guard.GuardAdvisors;
import org.example.docmind.observe.UsageAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The one place the app sends prompts through. It sets the model and temperature and adds the
 * {@link RetryAdvisor} (retry + flash -> lite fallback) to every request.
 *
 * The SDK's own hidden retry is turned off in config/GeminiClientConfig, so RetryAdvisor is the only retry.
 * Why not spring.ai.retry.*? Spring AI's retry only catches TransientAiException, but the Gemini
 * model throws its own SDK errors, so a 503 would never be retried.
 */
@Service
public class ResilientChat {

    /** The text answer and the model that really produced it (it can differ after a fallback). */
    public record Result(String answer, String model) {
    }

    /** Any kind of answer (text, a record, a list...) and the model that produced it. */
    public record Answer<T>(T value, String model) {
    }

    private final ChatClient chatClient;
    private final RetryAdvisor retryAdvisor;
    private final ThrottleAdvisor throttleAdvisor;
    private final GuardAdvisors guards;
    private final List<Advisor> usage;
    private final ModelProperties properties;

    @Autowired
    public ResilientChat(ChatClient chatClient, RetryAdvisor retryAdvisor, ThrottleAdvisor throttleAdvisor,
                         GuardAdvisors guards, UsageAdvisor usageAdvisor, ModelProperties properties) {
        this.chatClient = chatClient;
        this.retryAdvisor = retryAdvisor;
        this.throttleAdvisor = throttleAdvisor;
        this.guards = guards;
        this.usage = usageAdvisor == null ? List.of() : List.of(usageAdvisor);
        this.properties = properties;
    }

    /** Without guardrails: for unit tests of other features. */
    public ResilientChat(ChatClient chatClient, RetryAdvisor retryAdvisor, ThrottleAdvisor throttleAdvisor,
                         ModelProperties properties) {
        this(chatClient, retryAdvisor, throttleAdvisor, GuardAdvisors.none(), null, properties);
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
        var usedModel = new AtomicReference<String>();
        T value = read.apply(prepare(choice, temperature, usedModel, prompt).call());
        return new Answer<>(value, usedModel.get());
    }

    /**
     * Streams the answer piece by piece (retry only before the first piece).
     */
    public Flux<String> stream(ModelChoice choice, UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        return Flux.defer(() -> prepare(choice, null, new AtomicReference<>(), prompt).stream().content())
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

    private ChatClient.ChatClientRequestSpec prepare(ModelChoice choice, Double temperature,
                                                     AtomicReference<String> usedModel,
                                                     UnaryOperator<ChatClient.ChatClientRequestSpec> prompt) {
        // Request options: only what we set here changes; everything else
        // (e.g. max-output-tokens from application.yaml) keeps the default.
        var options = ChatOptions.builder().model(choice.modelName(properties.models())).temperature(temperature);
        return prompt.apply(chatClient.prompt())
                .options(options)
                .advisors(guards.list())                    // phase 13: guardrails first and last
                .advisors(retryAdvisor, throttleAdvisor)
                .advisors(usage)                            // phase 14: tokens and quota per real call
                .advisors(a -> a.param(RetryAdvisor.USED_MODEL, usedModel));
    }
}
