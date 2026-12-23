package org.example.docmind.agents;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.rag.RagAnswer;
import org.example.docmind.rag.RagService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/**
 * Pattern 4, orchestrator-workers: one call (the orchestrator) decides the sub-tasks at run time,
 * workers do them, and a last call combines the results. Unlike the parallel pattern, the list of
 * sub-tasks is not fixed in code: the model plans it for each request.
 * Here each worker is a RAG question against the documents.
 */
@Service
public class OrchestratorWorkflow {

    static final int MAX_SUBTASKS = 4;

    public record SubTask(@JsonPropertyDescription("A short, standalone question about one topic, to look up in the shop's documents") String question) {
    }

    public record Plan(@JsonPropertyDescription("2 to 4 questions that together cover the task") List<SubTask> subTasks) {
    }

    public record WorkerResult(String question, String answer, List<RagAnswer.Source> sources) {
    }

    public record Output(List<WorkerResult> workers, String result) {
    }

    private final Workflows ai;
    private final RagService rag;

    public OrchestratorWorkflow(Workflows ai, RagService rag) {
        this.ai = ai;
        this.rag = rag;
    }

    public Output run(String task, List<String> steps) {
        Plan plan = ai.entity("""
                        You plan research for a task about Acme Coffee, a small coffee shop. Its documents cover the
                        staff handbook (hours, shifts, holidays, coffee rules, cleaning, safety) and a price list.
                        Split the task into 2 to 4 questions that can each be answered from those documents.
                        Each question must be about ONE topic only, for example "What are the cleaning rules?".
                        A question that mixes topics finds nothing in the search.""",
                task, Plan.class);
        // Untrusted model output: drop empty questions and never run more than MAX_SUBTASKS workers.
        List<String> questions = plan.subTasks() == null ? List.of() : plan.subTasks().stream()
                .map(SubTask::question)
                .filter(q -> q != null && !q.isBlank())
                .map(q -> q.length() > 300 ? q.substring(0, 300) : q)
                .distinct()
                .limit(MAX_SUBTASKS)
                .toList();
        steps.add("1. plan: " + questions);

        List<WorkerResult> results;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = questions.stream()
                    .map(q -> CompletableFuture.supplyAsync(ApiCallCounter.inherit(() -> {
                        var answer = rag.ask(q, null, null, ModelChoice.LITE);
                        return new WorkerResult(q, answer.answer(), answer.sources());
                    }), executor))
                    .toList();
            results = futures.stream().map(CompletableFuture::join).toList();
        }
        steps.add("2. workers: " + results.size() + " RAG answers");

        var notes = new StringBuilder();
        results.forEach(r -> notes.append("Q: ").append(r.question()).append("\nA: ").append(r.answer()).append("\n\n"));
        String result = ai.text("""
                        Write the result of the task using only the notes below. Use short Markdown sections.
                        If a note says it could not find something, say that the documents do not cover it.
                        Task: %s""".formatted(task), notes.toString(), 0.2);
        steps.add("3. synthesise");
        return new Output(results, result);
    }
}
