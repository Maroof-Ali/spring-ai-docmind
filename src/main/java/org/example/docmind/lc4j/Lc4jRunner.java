package org.example.docmind.lc4j;

import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.rag.DefaultRetrievalAugmentor;
import dev.langchain4j.rag.content.injector.DefaultContentInjector;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.Result;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.observe.CostCalculator;
import org.example.docmind.observe.UsageTracker;
import org.example.docmind.config.ModelProperties;
import org.example.docmind.eval.ComparisonRunner;
import org.example.docmind.guard.PiiMasker;
import org.example.docmind.rag.RagService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Phase 18: the comparison tasks with LangChain4j, for both models. The models are built by hand
 * (the starter only makes one), with the same limits as the Spring AI side: 1024 output tokens,
 * 60 s timeout, 3 tries. LangChain4j has no model fallback: a failing flash call stays a failure.
 */
@Component
public class Lc4jRunner implements ComparisonRunner {

    private record Services(String model, Lc4jAssistant chat, Lc4jExtractor extractor,
                            Lc4jToolAssistant tools, Lc4jDocAssistant docs) {
    }

    private final Map<ModelChoice, Services> services = new EnumMap<>(ModelChoice.class);
    private final Lc4jIngest ingest;
    private final ContentRetriever retriever;
    private final ThrottleAdvisor throttle;
    private final UsageTracker usage;
    private final CostCalculator costs;

    public Lc4jRunner(ModelProperties properties, Lc4jIngest ingest, Lc4jDocTools docTools,
                      @Lazy ContentRetriever lc4jContentRetriever, ThrottleAdvisor throttle, UsageTracker usage,
                      CostCalculator costs, @Value("${langchain4j.google-ai-gemini.chat-model.api-key}") String apiKey) {
        this.ingest = ingest;
        this.retriever = lc4jContentRetriever;
        this.throttle = throttle;
        this.usage = usage;
        this.costs = costs;
        for (ModelChoice choice : ModelChoice.values()) {
            String name = choice.modelName(properties.models());
            ChatModel plain = model(apiKey, name, false);
            services.put(choice, new Services(name,
                    AiServices.builder(Lc4jAssistant.class).chatModel(plain).build(),
                    AiServices.builder(Lc4jExtractor.class).chatModel(model(apiKey, name, true)).build(),
                    AiServices.builder(Lc4jToolAssistant.class).chatModel(plain).tools(docTools)
                            .maxSequentialToolsInvocations(5).build(),
                    AiServices.builder(Lc4jDocAssistant.class).chatModel(plain)
                            .retrievalAugmentor(DefaultRetrievalAugmentor.builder()
                                    .contentRetriever(lc4jContentRetriever)
                                    .contentInjector(DefaultContentInjector.builder()
                                            .promptTemplate(Lc4jConfig.RAG_TEMPLATE).build())
                                    .build())
                            .build()));
        }
    }

    private ChatModel model(String apiKey, String name, boolean jsonSchema) {
        var builder = GoogleAiGeminiChatModel.builder()
                .apiKey(apiKey)
                .modelName(name)
                .maxOutputTokens(1024)
                .timeout(Duration.ofSeconds(60))
                .maxRetries(3)
                // Gemini 3 sends a "thought signature" with each tool call and rejects the next turn
                // (HTTP 400) if it is not sent back. These two keep it and send it back.
                .returnThinking(true)
                .sendThinking(true)
                .listeners(List.of(new CountingListener(name)));
        if (jsonSchema) {
            builder.supportedCapabilities(Capability.RESPONSE_FORMAT_JSON_SCHEMA);
        }
        return builder.build();
    }

    /**
     * A LangChain4j listener sees every real request, also the ones inside a tool loop. That is the
     * LangChain4j way to observe calls (it cannot change or block them, unlike a Spring AI advisor).
     */
    private final class CountingListener implements ChatModelListener {
        private final String model;

        CountingListener(String model) {
            this.model = model;
        }

        @Override
        public void onRequest(ChatModelRequestContext context) {
            usage.request(model);
            ApiCallCounter.increment();
        }

        @Override
        public void onError(ChatModelErrorContext context) {
            usage.failed(model);
        }
    }

    /** Throttle one task and add its tokens (summed over the tool loop by LangChain4j) to the counters. */
    private <T> Result<T> call(String model, Supplier<Result<T>> work) {
        Result<T> result = throttle.around(work);
        var tokens = result.tokenUsage();
        int in = tokens == null || tokens.inputTokenCount() == null ? 0 : tokens.inputTokenCount();
        int out = tokens == null || tokens.outputTokenCount() == null ? 0 : tokens.outputTokenCount();
        usage.tokens(model, in, out);
        ApiCallCounter.addUsage(in, out, costs.paidCost(model, in, out));
        return result;
    }

    @Override
    public String framework() {
        return "langchain4j";
    }

    @Override
    public Output chat(String message, ModelChoice model) {
        var s = services.get(model);
        return Output.text(call(s.model(), () -> s.chat().chat(PiiMasker.mask(message))).content());
    }

    @Override
    public Output summarise(String text, ModelChoice model) {
        var s = services.get(model);
        var summary = call(s.model(), () -> s.extractor().summarise(PiiMasker.mask(text))).content();
        return new Output(null, summary, java.util.List.of());
    }

    @Override
    public Output useTools(String message, ModelChoice model) {
        var s = services.get(model);
        // LangChain4j runs the whole tool loop inside this one call (max 5 tool rounds).
        // The throttle takes one slot for it; the listener still counts every request.
        var result = call(s.model(), () -> s.tools().chat(PiiMasker.mask(message)));
        var used = result.toolExecutions() == null ? List.<String>of()
                : result.toolExecutions().stream().map(t -> t.request().name()).toList();
        return new Output(result.content(), null, used);
    }

    @Override
    public Output ask(String question, ModelChoice model) {
        ingest.ensureLoaded();
        var s = services.get(model);
        String masked = PiiMasker.mask(question);
        if (retriever.retrieve(Query.from(masked)).isEmpty()) {
            return Output.text(RagService.NOT_FOUND);
        }
        return Output.text(call(s.model(), () -> s.docs().ask(masked)).content());
    }
}
