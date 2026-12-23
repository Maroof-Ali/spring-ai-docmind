package org.example.docmind.decision;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.common.BadRequestException;
import org.example.docmind.observe.UsageTracker;
import org.example.docmind.rag.RagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionPrompt;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.ai.decision.question.ScoreQuestion;
import org.springframework.ai.decision.question.YesNoQuestion;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Phase 16: "is this answer grounded in the documents?" with Spring AI 2.1's DecisionModel.
 *
 * A decision model does not write text. You give it an input and named questions, and it returns
 * typed answers with probabilities: a yes/no with P(yes), or a score on a scale you define.
 * Both questions are answered in ONE call. No parsing of free text, so no "Yes." vs "yes" problems
 * like the phase 15 judges.
 */
@Service
public class GroundingService {

    private static final Logger log = LoggerFactory.getLogger(GroundingService.class);

    static final String GROUNDED = "grounded";
    static final String CONFIDENCE = "confidence";

    static final YesNoQuestion GROUNDED_QUESTION = YesNoQuestion.builder()
            .text("Is every claim in the answer supported by the context documents?")
            .whenYes("Each fact in the answer can be found in the context.")
            .whenNo("The answer contains at least one fact that is missing from, or contradicts, the context.")
            .build();

    static final ScoreQuestion CONFIDENCE_QUESTION = ScoreQuestion.builder()
            .text("How well does the context support the answer to the question?")
            .level("1", "Not supported at all: the answer is a guess or contradicts the context")
            .level("2", "Weakly supported: only small parts are in the context")
            .level("3", "Partly supported: the main point is there, some details are not")
            .level("4", "Mostly supported: all main facts are there, wording differs")
            .level("5", "Fully supported: every fact is stated in the context")
            .build();

    private static final int MAX_CHARS = 4000;

    private final DecisionModel decisionModel;
    private final RagService rag;
    private final VectorStore vectorStore;
    private final ThrottleAdvisor throttle;
    private final UsageTracker usage;
    private final String decisionModelName;
    private final int topK;

    public GroundingService(DecisionModel decisionModel, RagService rag, VectorStore vectorStore,
                            ThrottleAdvisor throttle, UsageTracker usage,
                            @Value("${spring.ai.google.genai.decision.model:decision}") String decisionModelName,
                            @Value("${docmind.rag.top-k:4}") int topK) {
        this.usage = usage;
        this.decisionModelName = decisionModelName;
        this.decisionModel = decisionModel;
        this.rag = rag;
        this.vectorStore = vectorStore;
        this.throttle = throttle;
        this.topK = topK;
    }

    /** Answer with RAG first (phase 9), then check that answer against the chunks RAG used. */
    public GroundingCheck askAndCheck(String question) {
        var detailed = rag.askDetailed(question, null, null, ModelChoice.LITE);
        return check(question, detailed.answer().answer(), detailed.context());
    }

    /** Check any answer (for example one you wrote) against the best matching chunks. */
    public GroundingCheck checkAnswer(String question, String answer) {
        if (answer == null || answer.isBlank()) {
            throw new BadRequestException("'answer' must not be empty.");
        }
        if (answer.length() > MAX_CHARS) {
            throw new BadRequestException("'answer' is too long (max " + MAX_CHARS + " characters).");
        }
        var context = vectorStore.similaritySearch(SearchRequest.builder().query(question).topK(topK).build());
        return check(question, answer, context);
    }

    GroundingCheck check(String question, String answer, List<Document> context) {
        List<String> sources = context.stream()
                .map(d -> String.valueOf(d.getMetadata().getOrDefault("source", "?"))).distinct().toList();
        if (context.isEmpty()) {
            // Nothing to check against: no call needed.
            return new GroundingCheck(question, answer, sources, false, 0.0, 1, 0.0, false, null);
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("question", question);
        fields.put("answer", answer);
        fields.put("context", context.stream().map(Document::getText).collect(Collectors.joining("\n---\n")));

        var prompt = DecisionPrompt.builder()
                .input(DecisionInput.fields(fields))
                .question(GROUNDED, GROUNDED_QUESTION)
                .question(CONFIDENCE, CONFIDENCE_QUESTION)
                .build();
        String requested = decisionModelName;
        DecisionResponse response = throttle.around(() -> {
            usage.request(requested);   // shows up in GET /api/usage like the chat models
            ApiCallCounter.increment();
            return decisionModel.call(prompt);
        });
        String model = response.getMetadata() == null ? null : response.getMetadata().getModel();
        if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            var u = response.getMetadata().getUsage();
            long in = u.getPromptTokens() == null ? 0 : u.getPromptTokens();
            long out = u.getCompletionTokens() == null ? 0 : u.getCompletionTokens();
            usage.tokens(requested, in, out);
            ApiCallCounter.addUsage(in, out, 0.0);   // for the X-Tokens-* headers (no price known yet)
        }

        if (response.isRefused(GROUNDED) || response.isRefused(CONFIDENCE)) {
            log.warn("The decision model refused to judge the answer");
            return new GroundingCheck(question, answer, sources, false, 0.0, 0, 0.0, true, model);
        }
        var yesNo = response.getYesNo(GROUNDED);
        var score = response.getScore(CONFIDENCE);
        // Levels count from 0; our labels start at 1.
        return new GroundingCheck(question, answer, sources, yesNo.isYes(), round(yesNo.getProbability()),
                score.getNearestLevel() + 1, round(score.getValue() + 1), false, model);
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
