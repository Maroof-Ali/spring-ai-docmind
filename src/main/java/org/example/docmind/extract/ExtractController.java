package org.example.docmind.extract;

import jakarta.validation.Valid;
import org.example.docmind.chat.ModelChoice;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Phase 4: structured output endpoints. Each call uses 1 Gemini request (more if the JSON must be fixed). */
@RestController
@RequestMapping("/api/extract")
public class ExtractController {

    /** What the summary endpoint returns: the record plus which model and how many tokens. */
    public record SummaryResponse(DocSummary summary, String model, Integer totalTokens) {
    }

    public record SectionsResponse(List<DocSummary> sections, String model) {
    }

    private final ExtractService extractService;

    public ExtractController(ExtractService extractService) {
        this.extractService = extractService;
    }

    /** POST /api/extract/summary {"text": "..."} -> one DocSummary */
    @PostMapping("/summary")
    public SummaryResponse summary(@Valid @RequestBody ExtractRequest request,
                                   @RequestParam(required = false) String model) {
        var result = extractService.summariseWithMetadata(request.text(), ModelChoice.parse(model));
        var usage = result.response().getMetadata().getUsage();
        return new SummaryResponse(result.entity(),
                result.response().getMetadata().getModel(),
                usage == null ? null : usage.getTotalTokens());
    }

    /** POST /api/extract/sections {"text": "..."} -> a list of DocSummary, one per section */
    @PostMapping("/sections")
    public SectionsResponse sections(@Valid @RequestBody ExtractRequest request,
                                     @RequestParam(required = false) String model) {
        var answer = extractService.summariseSections(request.text(), ModelChoice.parse(model));
        return new SectionsResponse(answer.value(), answer.model());
    }
}
