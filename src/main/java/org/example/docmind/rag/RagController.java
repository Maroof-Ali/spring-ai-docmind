package org.example.docmind.rag;

import jakarta.validation.Valid;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.session.ConversationMemory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Phase 9: ask questions about the ingested documents. Run POST /api/ingest first. */
@RestController
@RequestMapping("/api/ask")
public class RagController {

    private final RagService ragService;

    public RagController(RagService ragService) {
        this.ragService = ragService;
    }

    /** POST /api/ask {"question": "...", "source": optional}: QuestionAnswerAdvisor (1 model call). */
    @PostMapping
    public RagAnswer ask(@Valid @RequestBody AskRequest request,
                         @RequestParam(required = false) String model,
                         @RequestHeader(name = ConversationMemory.HEADER, required = false) String sessionId) {
        return ragService.ask(request.question(), request.source(), validSession(sessionId), ModelChoice.parse(model));
    }

    /** POST /api/ask/v2: RetrievalAugmentationAdvisor with query rewriting (2 to 3 model calls). */
    @PostMapping("/v2")
    public RagAnswer askAdvanced(@Valid @RequestBody AskRequest request,
                                 @RequestParam(required = false) String model,
                                 @RequestHeader(name = ConversationMemory.HEADER, required = false) String sessionId) {
        return ragService.askAdvanced(request.question(), request.source(), validSession(sessionId), ModelChoice.parse(model));
    }

    private static String validSession(String sessionId) {
        return sessionId == null ? null : ConversationMemory.validId(sessionId);
    }
}
