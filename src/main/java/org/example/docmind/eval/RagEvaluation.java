package org.example.docmind.eval;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.observe.UsageAdvisor;
import org.example.docmind.rag.RagAnswer;
import org.example.docmind.rag.RagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Phase 15: run evaluation questions through RAG (/api/ask logic) and let a model judge each answer.
 *
 * Per question: 1 call for the answer, then two "model-as-judge" calls:
 * - RelevancyEvaluator: does the answer fit the question AND the retrieved context?
 * - FactCheckingEvaluator: is every claim in the answer supported by the retrieved context?
 * Plus one check without any model: was the expected source file among the retrieved sources?
 * The judge is the default Gemini model (lite) at temperature 0, throttled like every other call.
 */
@Service
public class RagEvaluation {

    private static final Logger log = LoggerFactory.getLogger(RagEvaluation.class);

    // Spring AI's default judge prompts accept only the exact answer "yes" (ignoring case).
    // Models like to add a full stop or a sentence, which silently counts as "no". So we say it clearly.
    private static final String ONE_WORD = "\nAnswer with exactly one word, YES or NO, without punctuation.";

    private static final String RELEVANCY_PROMPT = """
            Your task is to evaluate if the response for the query is in line with the context information provided.
            Answer YES if the response answers the query and is in line with the context information, otherwise NO.

            Query:
            {query}

            Response:
            {response}

            Context:
            {context}
            """ + ONE_WORD;

    private static final String FACT_PROMPT = """
            Evaluate whether or not the following claim is supported by the provided document.
            Answer YES if the claim is supported, or NO if it is not.

            Document:
            {document}

            Claim:
            {claim}
            """ + ONE_WORD;

    public record Score(EvalQuestion question, String answer, List<RagAnswer.Source> sources,
                        boolean sourceHit, boolean relevant, boolean factual, int apiCalls, long tokens) {

        public int points() {
            return (sourceHit ? 1 : 0) + (relevant ? 1 : 0) + (factual ? 1 : 0);
        }
    }

    private final RagService rag;
    private final RelevancyEvaluator relevancy;
    private final FactCheckingEvaluator factChecking;

    public RagEvaluation(RagService rag, ChatClient.Builder chatClientBuilder, RetryAdvisor retry, ThrottleAdvisor throttle,
                         ObjectProvider<UsageAdvisor> usage) {
        this.rag = rag;
        // The judge needs the same retry on 503 as every other call: one busy moment must not end the suite.
        var judge = chatClientBuilder.defaultOptions(ChatOptions.builder().temperature(0.0)).defaultAdvisors(retry, throttle);
        usage.ifAvailable(judge::defaultAdvisors);
        this.relevancy = RelevancyEvaluator.builder().chatClientBuilder(judge.clone())
                .promptTemplate(new PromptTemplate(RELEVANCY_PROMPT)).build();
        this.factChecking = FactCheckingEvaluator.builder(judge.clone()).evaluationPrompt(FACT_PROMPT).build();
    }

    public List<Score> run(List<EvalQuestion> questions) {
        List<Score> scores = new ArrayList<>();
        for (EvalQuestion q : questions) {
            scores.add(score(q));
            log.info("Eval {}/{} done", scores.size(), questions.size());
        }
        return scores;
    }

    Score score(EvalQuestion q) {
        var counted = ApiCallCounter.count(() -> {
            var detailed = rag.askDetailed(q.question(), null, null, ModelChoice.LITE);
            var answer = detailed.answer();
            boolean sourceHit = answer.sources().stream().anyMatch(s -> s.file().equals(q.source()));
            boolean relevant = false;
            boolean factual = false;
            if (!detailed.context().isEmpty() && !RagService.NOT_FOUND.equals(answer.answer())) {
                var request = new EvaluationRequest(q.question(), detailed.context(), answer.answer());
                relevant = relevancy.evaluate(request).isPass();
                factual = factChecking.evaluate(request).isPass();
            }
            var stats = ApiCallCounter.current();
            return new Score(q, answer.answer(), answer.sources(), sourceHit, relevant, factual, 0,
                    stats == null ? 0 : stats.tokensIn() + stats.tokensOut());
        });
        var s = counted.value();
        return new Score(s.question(), s.answer(), s.sources(), s.sourceHit(), s.relevant(), s.factual(), counted.calls(), s.tokens());
    }

    /** Judge one answer against a context directly (used to test the judge itself). */
    public boolean isFactual(String question, List<org.springframework.ai.document.Document> context, String answer) {
        return factChecking.evaluate(new EvaluationRequest(question, context, answer)).isPass();
    }

    /** A Markdown report: one row per question and the total. */
    public static String report(List<Score> scores, String title) {
        var sb = new StringBuilder("# " + title + "\n\n");
        sb.append("| # | Question | Source hit | Relevant | Factual | Calls | Answer |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- |\n");
        for (Score s : scores) {
            sb.append(String.format(Locale.ROOT, "| %d | %s | %s | %s | %s | %d | %s |%n",
                    s.question().id(), s.question().question(), mark(s.sourceHit()), mark(s.relevant()), mark(s.factual()),
                    s.apiCalls(), oneLine(s.answer())));
        }
        int points = scores.stream().mapToInt(Score::points).sum();
        int max = scores.size() * 3;
        sb.append(String.format(Locale.ROOT, "%n**Total: %d / %d points (%.0f %%)**. Source hit %d/%d, relevant %d/%d, factual %d/%d. "
                        + "Model calls: %d, tokens: %d.%n",
                points, max, max == 0 ? 0 : 100.0 * points / max,
                count(scores, Score::sourceHit), scores.size(), count(scores, Score::relevant), scores.size(),
                count(scores, Score::factual), scores.size(),
                scores.stream().mapToInt(Score::apiCalls).sum(), scores.stream().mapToLong(Score::tokens).sum()));
        return sb.toString();
    }

    private static long count(List<Score> scores, java.util.function.Predicate<Score> p) {
        return scores.stream().filter(p).count();
    }

    private static String mark(boolean ok) {
        return ok ? "yes" : "**no**";
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "";
        }
        String t = text.replace("\n", " ").replace("|", "/");
        return t.length() > 90 ? t.substring(0, 90) + "..." : t;
    }

    /** Overall score from 0 to 1. */
    public static double total(List<Score> scores) {
        return scores.isEmpty() ? 0 : scores.stream().mapToInt(Score::points).sum() / (3.0 * scores.size());
    }
}
