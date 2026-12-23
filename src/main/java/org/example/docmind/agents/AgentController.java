package org.example.docmind.agents;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.common.BadRequestException;
import org.example.docmind.ingest.DocumentText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Phase 10: the five workflow patterns. Every response shows its steps and how many model calls it made. */
@RestController
@RequestMapping("/api/agents")
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    public record TextRequest(@NotBlank @Size(max = 2000) String text) {
    }

    /** Either a document name from docs-sample/ or pasted text. */
    public record DocumentRequest(@Size(max = 200) String document, @Size(max = 20_000) String text) {
    }

    public record DocumentsRequest(@Size(max = 5) List<@NotBlank String> documents) {
    }

    private final ChainWorkflow chain;
    private final RoutingWorkflow routing;
    private final ParallelWorkflow parallel;
    private final OrchestratorWorkflow orchestrator;
    private final EvaluatorOptimizerWorkflow optimizer;
    private final DocumentText documents;

    public AgentController(ChainWorkflow chain, RoutingWorkflow routing, ParallelWorkflow parallel,
                           OrchestratorWorkflow orchestrator, EvaluatorOptimizerWorkflow optimizer, DocumentText documents) {
        this.chain = chain;
        this.routing = routing;
        this.parallel = parallel;
        this.orchestrator = orchestrator;
        this.optimizer = optimizer;
        this.documents = documents;
    }

    /** Chain: summarise -> action items -> checklist. 3 calls. */
    @PostMapping("/chain")
    public WorkflowResult<ChainWorkflow.Output> chain(@Valid @RequestBody DocumentRequest request) {
        String text;
        if (request.document() != null && !request.document().isBlank()) {
            text = documents.read(request.document());
        } else if (request.text() != null && !request.text().isBlank()) {
            text = request.text();
        } else {
            throw new BadRequestException("Send either 'document' (a file name) or 'text'.");
        }
        return run("chain", steps -> chain.run(text, steps));
    }

    /** Routing: classify, then chat, RAG or tools. 2 or more calls. */
    @PostMapping("/route")
    public WorkflowResult<RoutingWorkflow.Output> route(@Valid @RequestBody TextRequest request) {
        return run("route", steps -> routing.run(request.text(), steps));
    }

    /** Parallel: summarise several documents at once, then merge. n + 1 calls. */
    @PostMapping("/parallel")
    public WorkflowResult<ParallelWorkflow.Output> parallel(@Valid @RequestBody(required = false) DocumentsRequest request) {
        return run("parallel", steps -> parallel.run(request == null ? null : request.documents(), steps));
    }

    /** Orchestrator-workers: plan sub-questions, answer each with RAG, combine. Up to 6 calls. */
    @PostMapping("/orchestrate")
    public WorkflowResult<OrchestratorWorkflow.Output> orchestrate(@Valid @RequestBody TextRequest request) {
        return run("orchestrate", steps -> orchestrator.run(request.text(), steps));
    }

    /** Evaluator-optimizer: draft, review, improve; at most 3 rounds. 2 to 6 calls. */
    @PostMapping("/optimize")
    public WorkflowResult<EvaluatorOptimizerWorkflow.Output> optimize(@Valid @RequestBody TextRequest request) {
        return run("optimize", steps -> optimizer.run(request.text(), steps));
    }

    private <T> WorkflowResult<T> run(String name, Function<List<String>, T> workflow) {
        long start = System.currentTimeMillis();
        List<String> steps = java.util.Collections.synchronizedList(new ArrayList<>());
        var counted = ApiCallCounter.count(() -> workflow.apply(steps));
        long ms = System.currentTimeMillis() - start;
        log.info("Workflow {} made {} model calls in {} ms", name, counted.calls(), ms);
        return new WorkflowResult<>(counted.value(), List.copyOf(steps), counted.calls(), ms);
    }
}
