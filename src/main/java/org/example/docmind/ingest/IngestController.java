package org.example.docmind.ingest;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Phase 8: ingest the documents and search them. No Gemini calls: embeddings are local. */
@RestController
public class IngestController {

    private final IngestService ingestService;
    private final VectorStore vectorStore;

    public IngestController(IngestService ingestService, VectorStore vectorStore) {
        this.ingestService = ingestService;
        this.vectorStore = vectorStore;
    }

    /** POST /api/ingest: read docs-sample/ into the vector store. Safe to run again. */
    @PostMapping("/api/ingest")
    public IngestService.Result ingest() {
        return ingestService.ingestAll();
    }

    /** GET /api/ingest/sources: file names you can use as a "source" filter. */
    @GetMapping("/api/ingest/sources")
    public List<String> sources() {
        return ingestService.sources();
    }

    /** GET /api/search?q=holiday&k=5: the k chunks most similar to the question, best first. */
    @GetMapping("/api/search")
    public List<SearchHit> search(@RequestParam @NotBlank @Size(max = 500) String q,
                                  @RequestParam(defaultValue = "5") @Min(1) @Max(20) int k,
                                  @RequestParam(defaultValue = "0.0") @DecimalMin("0.0") @DecimalMax("1.0") double threshold) {
        var request = SearchRequest.builder().query(q).topK(k).similarityThreshold(threshold).build();
        return vectorStore.similaritySearch(request).stream()
                .map(d -> new SearchHit(
                        String.valueOf(d.getMetadata().get(IngestService.SOURCE)),
                        d.getMetadata().get(IngestService.PAGE),
                        d.getScore() == null ? 0.0 : Math.round(d.getScore() * 1000) / 1000.0,
                        d.getText()))
                .toList();
    }
}
