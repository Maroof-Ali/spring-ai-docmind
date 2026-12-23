package org.example.docmind.rag;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.observe.UsageAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.example.docmind.common.BadRequestException;
import org.example.docmind.ingest.IngestService;
import org.example.docmind.session.ConversationMemory;
import org.example.docmind.tools.DocsFolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;
import org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer;
import org.springframework.ai.rag.preretrieval.query.transformation.QueryTransformer;
import org.springframework.ai.rag.preretrieval.query.transformation.RewriteQueryTransformer;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/**
 * Phase 9: RAG (retrieval-augmented generation): find the chunks that match the question,
 * put them into the prompt, and let the model answer only from them.
 *
 * Two versions, to compare:
 * - v1 {@link #ask}: QuestionAnswerAdvisor. One model call. Searches with the question as typed.
 * - v2 {@link #askAdvanced}: RetrievalAugmentationAdvisor, a pipeline of small steps:
 *   (compress the follow-up with the chat history) -> rewrite the question for search -> retrieve
 *   -> augment the prompt. Better search, but 1 to 2 extra model calls.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);
    public static final String NOT_FOUND = "I could not find this in your documents.";

    private final ResilientChat chat;
    private final VectorStore vectorStore;
    private final DocsFolder docs;
    private final ConversationMemory memory;
    private final ChatClient.Builder helperClient;
    private final PromptTemplate qaTemplate;
    private final PromptTemplate contextTemplate;
    private final int topK;
    private final double threshold;

    public RagService(ResilientChat chat, VectorStore vectorStore, DocsFolder docs, ConversationMemory memory,
                      ChatClient.Builder chatClientBuilder, RetryAdvisor retryAdvisor, ThrottleAdvisor throttleAdvisor,
                      ObjectProvider<UsageAdvisor> usage,
                      @Value("classpath:prompts/rag-qa.st") Resource qaPrompt,
                      @Value("classpath:prompts/rag-context.st") Resource contextPrompt,
                      @Value("${docmind.rag.top-k:4}") int topK,
                      @Value("${docmind.rag.similarity-threshold:0.4}") double threshold) {
        this.chat = chat;
        this.vectorStore = vectorStore;
        this.docs = docs;
        this.memory = memory;
        // The query transformers (rewrite, compress) make their own small model calls with this client.
        // Temperature 0: we want the same rewrite for the same question.
        this.helperClient = chatClientBuilder.defaultOptions(ChatOptions.builder().temperature(0.0))
                .defaultAdvisors(retryAdvisor, throttleAdvisor);
        usage.ifAvailable(this.helperClient::defaultAdvisors);
        this.qaTemplate = new PromptTemplate(qaPrompt);
        this.contextTemplate = new PromptTemplate(contextPrompt);
        this.topK = topK;
        this.threshold = threshold;
    }

    /** The answer plus the chunks that were put into the prompt (phase 15 needs them to judge the answer). */
    public record Detailed(RagAnswer answer, List<Document> context) {
    }

    /** v1: QuestionAnswerAdvisor. */
    public RagAnswer ask(String question, String source, String sessionId, ModelChoice model) {
        return askDetailed(question, source, sessionId, model).answer();
    }

    public Detailed askDetailed(String question, String source, String sessionId, ModelChoice model) {
        String file = checkSource(source);
        Filter.Expression filter = file == null ? null : new FilterExpressionBuilder().eq(IngestService.SOURCE, file).build();

        // Without a conversation, check first (the search is local and free): if no chunk is
        // similar enough, we answer "not found" without spending a Gemini request.
        if (sessionId == null) {
            var builder = SearchRequest.builder().query(question).topK(topK).similarityThreshold(threshold);
            if (filter != null) {
                builder.filterExpression(filter);
            }
            if (vectorStore.similaritySearch(builder.build()).isEmpty()) {
                log.info("RAG v1: no chunk above {} for the question, no model call", threshold);
                return new Detailed(new RagAnswer(NOT_FOUND, List.of(), null, question), List.of());
            }
        }

        var advisor = QuestionAnswerAdvisor.builder(vectorStore)
                .searchRequest(SearchRequest.builder().topK(topK).similarityThreshold(threshold).build())
                .promptTemplate(qaTemplate)
                .build();

        UnaryOperator<ChatClient.ChatClientRequestSpec> prompt = p -> {
            var spec = withMemory(p.user(question), sessionId).advisors(advisor);
            // The filter is a per-request parameter, written in Spring AI's filter language.
            return file == null ? spec : spec.advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION,
                    IngestService.SOURCE + " == '" + file + "'"));
        };
        var answer = chat.call(model, 0.0, prompt, ChatClient.CallResponseSpec::chatClientResponse);
        return toAnswer(answer, QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS, question, sessionId);
    }

    /** v2: RetrievalAugmentationAdvisor with query rewriting (and compression for follow-ups). */
    public RagAnswer askAdvanced(String question, String source, String sessionId, ModelChoice model) {
        String file = checkSource(source);
        var searched = new AtomicReference<>(question);

        var retriever = VectorStoreDocumentRetriever.builder()
                .vectorStore(vectorStore)
                .topK(topK)
                .similarityThreshold(threshold);
        if (file != null) {
            retriever.filterExpression(new FilterExpressionBuilder().eq(IngestService.SOURCE, file).build());
        }

        List<QueryTransformer> transformers = new ArrayList<>();
        if (sessionId != null) {
            // "And part-time staff?" + history -> "How much holiday do part-time staff get?"
            transformers.add(onlyWithHistory(logged("compress",
                    CompressionQueryTransformer.builder().chatClientBuilder(helperClient.clone()).build())));
        }
        transformers.add(logged("rewrite", RewriteQueryTransformer.builder()
                .chatClientBuilder(helperClient.clone())
                .targetSearchSystem("vector store with a small coffee shop's handbook, opening hours and prices")
                .build()));
        // Remember the final search text so we can show it in the answer.
        transformers.add(q -> {
            searched.set(q.text());
            return q;
        });

        var advisor = RetrievalAugmentationAdvisor.builder()
                .queryTransformers(transformers)
                .documentRetriever(retriever.build())
                .queryAugmenter(ContextualQueryAugmenter.builder()
                        .promptTemplate(contextTemplate)
                        .allowEmptyContext(false)      // no chunks -> the model is told to say it cannot answer
                        .build())
                .build();

        var answer = chat.call(model, 0.0, p -> withMemory(p.user(question), sessionId).advisors(advisor),
                ChatClient.CallResponseSpec::chatClientResponse);
        return toAnswer(answer, RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT, searched.get(), sessionId).answer();
    }

    private ChatClient.ChatClientRequestSpec withMemory(ChatClient.ChatClientRequestSpec spec, String sessionId) {
        return sessionId == null ? spec : memory.with(sessionId).apply(spec);
    }

    @SuppressWarnings("unchecked")
    private Detailed toAnswer(ResilientChat.Answer<ChatClientResponse> answer, String contextKey,
                               String searchQuery, String sessionId) {
        var response = answer.value();
        var documents = (List<Document>) response.context().getOrDefault(contextKey, List.of());
        String text = response.chatResponse() == null || response.chatResponse().getResult() == null
                ? null : response.chatResponse().getResult().getOutput().getText();

        // Never invent: with no matching chunk (and no conversation to answer from), use the fixed message.
        if (documents.isEmpty() && sessionId == null) {
            text = NOT_FOUND;
        }
        log.info("RAG: {} chunks for '{}', model {}", documents.size(), searchQuery, answer.model());
        return new Detailed(new RagAnswer(text, sources(documents), answer.model(), searchQuery), documents);
    }

    /** One entry per file and page, best score first. */
    static List<RagAnswer.Source> sources(List<Document> documents) {
        Map<String, RagAnswer.Source> unique = new LinkedHashMap<>();
        for (Document d : documents) {
            var file = String.valueOf(d.getMetadata().get(IngestService.SOURCE));
            var page = d.getMetadata().get(IngestService.PAGE);
            double score = d.getScore() == null ? 0.0 : Math.round(d.getScore() * 1000) / 1000.0;
            unique.merge(file + "#" + page, new RagAnswer.Source(file, page, score),
                    (a, b) -> a.score() >= b.score() ? a : b);
        }
        return unique.values().stream()
                .sorted((a, b) -> Double.compare(b.score(), a.score()))
                .toList();
    }

    /** The source filter must name a real document: this also keeps odd text out of the filter expression. */
    private String checkSource(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        if (!docs.listDocuments().contains(source) || source.equals("README.md")) {
            throw new BadRequestException("Unknown source '" + source + "'. Use a file name from GET /api/ingest/sources.");
        }
        return source;
    }

    /** The first question of a conversation has no history: skip compression and save a model call. */
    private static QueryTransformer onlyWithHistory(QueryTransformer transformer) {
        return query -> query.history().stream().anyMatch(m -> m.getMessageType() == MessageType.ASSISTANT)
                ? transformer.transform(query)
                : query;
    }

    private static QueryTransformer logged(String name, QueryTransformer transformer) {
        return query -> {
            var result = transformer.transform(query);
            log.info("RAG {}: '{}' -> '{}'", name, query.text(), result.text());
            return result;
        };
    }
}
