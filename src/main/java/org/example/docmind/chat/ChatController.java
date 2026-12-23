package org.example.docmind.chat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.example.docmind.session.ConversationMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Phases 1 and 2: chat endpoints.
 * Uses only Spring AI interfaces (ChatClient, ChatModel, ChatOptions), never Gemini classes,
 * so switching provider later is a config change.
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ResilientChat resilientChat;
    private final ChatModel chatModel;
    private final PromptTemplate explainTemplate;
    private final ConversationMemory memory;

    public ChatController(ResilientChat resilientChat, ChatModel chatModel, ConversationMemory memory,
                          @Value("classpath:prompts/explain.st") Resource explainPrompt) {
        this.resilientChat = resilientChat;
        this.chatModel = chatModel;
        this.memory = memory;
        this.explainTemplate = new PromptTemplate(explainPrompt);
    }

    /**
     * GET /api/chat?message=Hello&model=flash&temperature=0.0
     * model: lite (default) or flash. temperature: 0.0 (focused) to 2.0 (creative), optional.
     * Header X-Session-Id (optional, phase 6): remember earlier turns of this conversation.
     */
    @GetMapping
    public ChatResponseDto chat(@RequestParam @NotBlank @Size(max = 2000) String message,
                                @RequestParam(required = false) String model,
                                @RequestParam(required = false) @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,
                                @RequestHeader(value = ConversationMemory.HEADER, required = false) String sessionId) {
        var result = resilientChat.send(ModelChoice.parse(model), temperature, p -> {
            var spec = sessionId == null ? p : memory.with(sessionId).apply(p);
            return spec.user(message);
        });
        return new ChatResponseDto(result.answer(), result.model());
    }

    /** POST /api/chat/explain {"topic": "...", "level": "beginner"}: user message from prompts/explain.st */
    @PostMapping("/explain")
    public ChatResponseDto explain(@Valid @RequestBody ExplainRequest request,
                                   @RequestParam(required = false) String model) {
        String userMessage = explainTemplate.render(Map.of(
                "topic", request.topic(),
                "level", request.level().name()));
        var result = resilientChat.send(ModelChoice.parse(model), null, p -> p.user(userMessage));
        return new ChatResponseDto(result.answer(), result.model());
    }

    /** GET /api/chat/info -> the default model and output limit. No API call. */
    @GetMapping("/info")
    public ChatInfo info() {
        var options = chatModel.getDefaultOptions();
        return new ChatInfo(options.getModel(), options.getMaxTokens());
    }
}
