package org.example.docmind.eval;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.config.ModelProperties;
import org.example.docmind.eval.ComparisonRunner.Output;
import org.example.docmind.eval.ComparisonRunner.Task;
import org.example.docmind.ingest.IngestService;
import org.example.docmind.observe.UsageTracker;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 18: run chat, structured output, tools and RAG on both Gemini models with both frameworks,
 * 3 runs each (48 tasks, about 70 Gemini requests). Writes compare-results.csv in the project folder
 * and target/compare-summary.md.   Run rarely: ./mvnw test -Dgroups=eval -Dtest=ModelComparisonTest
 */
@Tag("eval")
@SpringBootTest
@TestPropertySource(properties = {
        // Below the free per-minute limit (LangChain4j tool loops run inside one slot). For flash (5/min): -Dcompare.rpm=4
        "docmind.throttle.requests-per-minute=${compare.rpm:12}",
        "docmind.throttle.max-wait=120s"})
class ModelComparisonTest {

    record Case(String input, Predicate<Output> correct) {
    }

    record Row(String model, String framework, Task task, int run, boolean correct, long timeMs, int calls,
               long tokensIn, long tokensOut, double costUsd, String modelsUsed, String error) {
    }

    static final String CHAT = "What is 17 + 25? Reply with the number only.";
    static final String TOOLS = "Read the document acme-coffee-handbook.md with your tools and tell me how many grams of coffee go into an espresso.";

    /** RAG: a different question in each run, with the facts the answer must contain. */
    static final List<Case> RAG = List.of(
            new Case("How many days of paid holiday do full-time staff get?", o -> has(o.text(), "25")),
            new Case("How many grams of coffee go into an espresso, and how long should it take?",
                    o -> has(o.text(), "18", "25", "30")),
            new Case("What are the opening hours on Saturday, and is the shop open on Sunday?",
                    o -> has(o.text(), "8", "14", "clos")));

    @Autowired
    List<ComparisonRunner> runners;

    @Autowired
    IngestService ingest;

    @Autowired
    UsageTracker usage;

    @Autowired
    ModelProperties properties;

    @Autowired
    org.example.docmind.common.AiFailureResolver failures;

    @Test
    void compareModelsAndFrameworks() throws Exception {
        ingest.ingestAll();
        String handbook = Files.readString(Path.of("docs-sample/acme-coffee-handbook.md"));
        List<Row> rows = new ArrayList<>();

        // Optional filters, to re-run a part: -Dcompare.models=flash -Dcompare.frameworks=langchain4j -Dcompare.tasks=tools -Dcompare.runs=1
        String models = System.getProperty("compare.models", "");
        String frameworks = System.getProperty("compare.frameworks", "");
        String tasks = System.getProperty("compare.tasks", "");
        int runs = Integer.parseInt(System.getProperty("compare.runs", "3"));
        for (int run = 1; run <= runs; run++) {
            for (ModelChoice model : ModelChoice.values()) {
                if (!models.isBlank() && !models.contains(model.name().toLowerCase(Locale.ROOT))) {
                    continue;
                }
                for (ComparisonRunner runner : runners) {
                    if (!frameworks.isBlank() && !frameworks.contains(runner.framework())) {
                        continue;
                    }
                    for (Task task : Task.values()) {
                        if (!tasks.isBlank() && !tasks.contains(task.name().toLowerCase(Locale.ROOT))) {
                            continue;
                        }
                        Case c = switch (task) {
                            case CHAT -> new Case(CHAT, o -> has(o.text(), "42"));
                            case STRUCTURED -> new Case(handbook, ModelComparisonTest::goodSummary);
                            case TOOLS -> new Case(TOOLS, o -> has(o.text(), "18") && o.toolsUsed().contains("readDocument"));
                            case RAG -> RAG.get(0);
                        };
                        if (task == Task.RAG) {
                            c = RAG.get(run - 1);
                        }
                        rows.add(runOne(runner, task, c, model, run));
                    }
                }
            }
        }

        // A filtered run writes its own file, so it never overwrites the full results.
        boolean filtered = !(models + frameworks + tasks).isBlank() || runs != 3;
        Files.writeString(Path.of(filtered ? "target/compare-results-partial.csv" : "compare-results.csv"), csv(rows));
        String summary = summary(rows);
        Files.writeString(Path.of("target/compare-summary.md"), summary);
        System.out.println(summary);
        assertThat(rows).isNotEmpty();
    }

    private Row runOne(ComparisonRunner runner, Task task, Case c, ModelChoice model, int run) {
        String modelName = model.modelName(properties.models());
        Map<String, Long> before = requestsPerModel();
        var stats = ApiCallCounter.Stats.root();
        Output output = null;
        String error = "";
        try {
            output = ApiCallCounter.within(stats, () -> runner.run(task, c.input(), model));
        } catch (Exception e) {
            // Spring AI wraps Gemini errors in RuntimeException("Failed to generate content"): resolve the
            // HTTP status the same way the REST endpoints do. LangChain4j's own exception names are clear.
            error = e.getClass().getSimpleName() + failures.resolve(e).map(f -> " " + f.status().value()).orElse("");
            String message = String.valueOf(e.getMessage()).replaceAll("\\s+", " ");
            System.out.println("  error: " + message.substring(0, Math.min(400, message.length())));
        }
        boolean correct = output != null && c.correct().test(output);
        Map<String, Long> after = requestsPerModel();
        String used = String.join("+", after.keySet().stream()
                .filter(m -> after.get(m) > before.getOrDefault(m, 0L)).toList());
        var row = new Row(modelName, runner.framework(), task, run, correct, stats.elapsedMs(), stats.calls(),
                stats.tokensIn(), stats.tokensOut(), stats.costUsd(), used, error);
        System.out.printf("%s %s %s run %d -> %s (%d ms, %d calls) %s%n", modelName, runner.framework(), task, run,
                correct ? "OK" : "WRONG", row.timeMs(), row.calls(), error);
        return row;
    }

    private Map<String, Long> requestsPerModel() {
        Map<String, Long> m = new TreeMap<>();
        usage.report().forEach((model, r) -> m.put(model, r.requests()));
        return m;
    }

    static boolean has(String text, String... parts) {
        if (text == null) {
            return false;
        }
        String t = text.toLowerCase(Locale.ROOT);
        for (String p : parts) {
            if (!t.contains(p.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    static boolean goodSummary(Output o) {
        var s = o.summary();
        return s != null && s.title() != null && !s.title().isBlank() && s.difficulty() != null
                && s.topics() != null && s.topics().size() >= 3 && s.topics().size() <= 6
                && s.keyPoints() != null && s.keyPoints().size() >= 3 && s.keyPoints().size() <= 5;
    }

    static String csv(List<Row> rows) {
        var sb = new StringBuilder("model,framework,task,run,correct,time_ms,model_calls,tokens_in,tokens_out,cost_usd,models_used,error\n");
        for (Row r : rows) {
            sb.append(String.format(Locale.ROOT, "%s,%s,%s,%d,%s,%d,%d,%d,%d,%.6f,%s,%s%n", r.model(), r.framework(),
                    r.task().name().toLowerCase(Locale.ROOT), r.run(), r.correct(), r.timeMs(), r.calls(),
                    r.tokensIn(), r.tokensOut(), r.costUsd(), r.modelsUsed(), r.error()));
        }
        return sb.toString();
    }

    /** One line per model, framework and task: correct runs, median time, average tokens. */
    static String summary(List<Row> rows) {
        var sb = new StringBuilder("| Model | Framework | Task | Correct | Median time (ms) | Avg calls | Avg tokens in / out | Avg paid cost (USD) | Models used |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        Map<String, List<Row>> groups = new TreeMap<>();
        rows.forEach(r -> groups.computeIfAbsent(r.model() + "|" + r.framework() + "|" + r.task().ordinal(), k -> new ArrayList<>()).add(r));
        groups.forEach((k, g) -> {
            var times = g.stream().mapToLong(Row::timeMs).sorted().toArray();
            sb.append(String.format(Locale.ROOT, "| %s | %s | %s | %d/%d | %d | %.1f | %.0f / %.0f | %.6f | %s |%n",
                    g.getFirst().model(), g.getFirst().framework(), g.getFirst().task().name().toLowerCase(Locale.ROOT),
                    g.stream().filter(Row::correct).count(), g.size(), times[times.length / 2],
                    g.stream().mapToInt(Row::calls).average().orElse(0),
                    g.stream().mapToLong(Row::tokensIn).average().orElse(0),
                    g.stream().mapToLong(Row::tokensOut).average().orElse(0),
                    g.stream().mapToDouble(Row::costUsd).average().orElse(0),
                    String.join(" ", g.stream().map(Row::modelsUsed).distinct().toList())));
        });
        return sb.toString();
    }
}
