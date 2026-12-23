package org.example.docmind.lc4j;

import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.ContentMetadata;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.service.Result;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.extract.DocSummary;
import org.example.docmind.guard.PiiMasker;
import org.example.docmind.observe.CostCalculator;
import org.example.docmind.observe.UsageTracker;
import org.example.docmind.rag.RagAnswer;
import org.example.docmind.rag.RagService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Phase 17: the LangChain4j versions of chat, structured output and RAG.
 * LangChain4j calls do not pass through Spring AI advisors, so this class does by hand what the
 * advisors do for Spring AI: throttle, mask personal data, count requests and tokens.
 */
@Service
public class Lc4jService {

    public record Answer<T>(T value, String model, Integer tokensIn, Integer tokensOut) {
    }

    private final Lc4jAssistant assistant;
    private final Lc4jExtractor extractor;
    private final Lc4jDocAssistant docAssistant;
    private final ContentRetriever retriever;
    private final Lc4jIngest ingest;
    private final ThrottleAdvisor throttle;
    private final UsageTracker usage;
    private final CostCalculator costs;
    private final String model;

    public Lc4jService(Lc4jAssistant lc4jAssistant, Lc4jExtractor lc4jExtractor,
                       @Lazy Lc4jDocAssistant lc4jDocAssistant, @Lazy ContentRetriever lc4jContentRetriever,
                       Lc4jIngest ingest, ThrottleAdvisor throttle, UsageTracker usage, CostCalculator costs,
                       @Value("${langchain4j.google-ai-gemini.chat-model.model-name}") String model) {
        this.assistant = lc4jAssistant;
        this.extractor = lc4jExtractor;
        this.docAssistant = lc4jDocAssistant;
        this.retriever = lc4jContentRetriever;
        this.ingest = ingest;
        this.throttle = throttle;
        this.usage = usage;
        this.costs = costs;
        this.model = model;
    }

    public Answer<String> chat(String message) {
        return call(() -> assistant.chat(PiiMasker.mask(message)), Result::content);
    }

    public Answer<DocSummary> summarise(String text) {
        return call(() -> extractor.summarise(PiiMasker.mask(text)), Result::content);
    }

    public Answer<RagAnswer> ask(String question) {
        ingest.ensureLoaded();
        String masked = PiiMasker.mask(question);
        // Like Spring AI v1: if nothing matches, do not call the model at all (and never let it guess).
        if (retriever.retrieve(Query.from(masked)).isEmpty()) {
            return new Answer<>(new RagAnswer(RagService.NOT_FOUND, List.of(), null, masked), model, 0, 0);
        }
        return call(() -> docAssistant.ask(masked), r -> new RagAnswer(r.content(),
                r.sources() == null ? List.of() : bestPerFile(r.sources()),
                model, masked));
    }

    /** Wrap one LangChain4j call: throttle, usage counting, and turning Result into our Answer. */
    private <T, R> Answer<R> call(Supplier<Result<T>> work, Function<Result<T>, R> read) {
        return call(model, work, read);
    }

    /** The same for any model name (phase 18 also uses the flash model). */
    <T, R> Answer<R> call(String model, Supplier<Result<T>> work, Function<Result<T>, R> read) {
        Result<T> result = throttle.around(() -> {
            usage.request(model);
            ApiCallCounter.increment();
            try {
                return work.get();
            } catch (RuntimeException e) {
                usage.failed(model);
                throw e;
            }
        });
        var tokens = result.tokenUsage();
        int in = tokens == null || tokens.inputTokenCount() == null ? 0 : tokens.inputTokenCount();
        int out = tokens == null || tokens.outputTokenCount() == null ? 0 : tokens.outputTokenCount();
        usage.tokens(model, in, out);
        ApiCallCounter.addUsage(in, out, costs.paidCost(model, in, out));
        return new Answer<>(read.apply(result), model, in, out);
    }

    /** One entry per file, with its best score (LangChain4j returns one Content per chunk). */
    static List<RagAnswer.Source> bestPerFile(List<Content> contents) {
        var best = new java.util.LinkedHashMap<String, RagAnswer.Source>();
        for (Content c : contents) {
            var s = source(c);
            best.merge(s.file(), s, (a, b) -> a.score() >= b.score() ? a : b);
        }
        return List.copyOf(best.values());
    }

    private static RagAnswer.Source source(Content content) {
        Object score = content.metadata().get(ContentMetadata.SCORE);
        return new RagAnswer.Source(content.textSegment().metadata().getString("file_name"), null,
                score instanceof Number n ? Math.round(n.doubleValue() * 1000) / 1000.0 : 0.0);
    }
}
