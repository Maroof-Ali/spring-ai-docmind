package org.example.docmind.lc4j;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.example.docmind.extract.DocSummary;
import org.example.docmind.extract.ExtractRequest;
import org.example.docmind.rag.AskRequest;
import org.example.docmind.rag.RagAnswer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Phase 17: the same three features as /api/chat, /api/extract/summary and /api/ask, built with LangChain4j. */
@RestController
@RequestMapping("/api/lc4j")
public class Lc4jController {

    private final Lc4jService service;
    private final Lc4jIngest ingest;

    public Lc4jController(Lc4jService service, Lc4jIngest ingest) {
        this.service = service;
        this.ingest = ingest;
    }

    /** GET /api/lc4j/chat?message=... */
    @GetMapping("/chat")
    public Lc4jService.Answer<String> chat(@RequestParam @NotBlank @Size(max = 4000) String message) {
        return service.chat(message);
    }

    /** POST /api/lc4j/summary {"text": "..."} -> DocSummary */
    @PostMapping("/summary")
    public Lc4jService.Answer<DocSummary> summary(@Valid @RequestBody ExtractRequest request) {
        return service.summarise(request.text());
    }

    /** POST /api/lc4j/ask {"question": "..."} -> answer with sources */
    @PostMapping("/ask")
    public Lc4jService.Answer<RagAnswer> ask(@Valid @RequestBody AskRequest request) {
        return service.ask(request.question());
    }

    /** POST /api/lc4j/ingest: (re)load docs-sample/ into the LangChain4j in-memory store. */
    @PostMapping("/ingest")
    public Lc4jIngest.Result ingest() {
        return ingest.ingest();
    }
}
