package org.example.docmind.tools;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.example.docmind.chat.ModelChoice;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Phase 7: chat with tools, and approve or deny tool calls that need a person's OK. */
@RestController
@RequestMapping("/api/tools")
public class ToolController {

    public record ToolChatRequest(@NotBlank @Size(max = 2000) String message) {
    }

    public record Decision(@NotNull Boolean approve) {
    }

    private final ToolAgent toolAgent;

    public ToolController(ToolAgent toolAgent) {
        this.toolAgent = toolAgent;
    }

    /** GET /api/tools: names of the tools the model can use. No API call. */
    @GetMapping
    public List<String> tools() {
        return toolAgent.toolNames();
    }

    /** POST /api/tools/chat {"message": "..."}: 200 with an answer, or 202 when an approval is needed. */
    @PostMapping("/chat")
    public ResponseEntity<ToolChatResult> chat(@Valid @RequestBody ToolChatRequest request,
                                               @RequestParam(required = false) String model) {
        return respond(toolAgent.chat(request.message(), ModelChoice.parse(model)));
    }

    /** POST /api/tools/approvals/{id} {"approve": true}: run (or skip) the paused tool calls and continue. */
    @PostMapping("/approvals/{id}")
    public ResponseEntity<ToolChatResult> decide(@PathVariable String id, @Valid @RequestBody Decision decision) {
        return respond(toolAgent.decide(id, decision.approve()));
    }

    private static ResponseEntity<ToolChatResult> respond(ToolChatResult result) {
        var status = result.status() == ToolChatResult.Status.CONFIRMATION_REQUIRED ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result);
    }
}
