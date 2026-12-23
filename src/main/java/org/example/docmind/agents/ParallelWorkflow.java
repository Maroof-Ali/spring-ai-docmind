package org.example.docmind.agents;

import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.common.BadRequestException;
import org.example.docmind.ingest.DocumentText;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/**
 * Pattern 3, parallelization ("sectioning"): independent pieces of work run at the same time,
 * then one more call merges the results. Faster than one after another, same number of calls.
 * The ThrottleAdvisor still limits how many run at once (free tier).
 */
@Service
public class ParallelWorkflow {

    static final int MAX_DOCUMENTS = 5;

    public record Output(Map<String, String> summaries, String merged) {
    }

    private final Workflows ai;
    private final DocumentText documents;

    public ParallelWorkflow(Workflows ai, DocumentText documents) {
        this.ai = ai;
        this.documents = documents;
    }

    public Output run(List<String> names, List<String> steps) {
        List<String> chosen = names == null || names.isEmpty() ? documents.names() : names;
        if (chosen.size() > MAX_DOCUMENTS) {
            throw new BadRequestException("At most " + MAX_DOCUMENTS + " documents at once.");
        }
        Map<String, String> texts = new LinkedHashMap<>();
        chosen.forEach(n -> texts.put(n, documents.read(n)));   // checks every name before any model call

        // Virtual threads: cheap threads that are fine for waiting on the network.
        Map<String, String> summaries = new LinkedHashMap<>();
        long start = System.currentTimeMillis();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<String, CompletableFuture<String>> futures = new LinkedHashMap<>();
            texts.forEach((name, text) -> futures.put(name, CompletableFuture.supplyAsync(ApiCallCounter.inherit(() ->
                    ai.text("Summarise this document in 3 short bullet points.", text, 0.0)), executor)));
            futures.forEach((name, f) -> summaries.put(name, f.join()));
        }
        steps.add("1. summarise " + summaries.size() + " documents in parallel: " + (System.currentTimeMillis() - start) + " ms");

        var all = new StringBuilder();
        summaries.forEach((name, s) -> all.append("## ").append(name).append("\n").append(s).append("\n\n"));
        String merged = ai.text("""
                You merge summaries of several documents into one short overview (at most 6 bullet points).
                Mention which document each point comes from, and point out any facts that disagree.""", all.toString(), 0.0);
        steps.add("2. merge");
        return new Output(summaries, merged);
    }
}
