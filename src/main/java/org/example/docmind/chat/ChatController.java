package org.example.docmind.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 1: the simplest possible chat.
 * Uses only Spring AI interfaces (ChatClient, ChatModel), never Gemini classes,
 * so switching provider later is a config change.
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatClient chatClient;
    private final ChatModel chatModel;

    public ChatController(ChatClient chatClient, ChatModel chatModel) {
        this.chatClient = chatClient;
        this.chatModel = chatModel;
    }

    /** GET /api/chat?message=Hello -> {"answer": "..."} (one Gemini request) */
    @GetMapping
    public ChatResponseDto chat(@RequestParam @NotBlank @Size(max = 2000) String message) {
        String answer = chatClient.prompt()
                .user(message)
                .call()
                .content();
        return new ChatResponseDto(answer);
    }

    /** GET /api/chat/info -> the default model and output limit. No API call. */
    @GetMapping("/info")
    public ChatInfo info() {
        var options = chatModel.getDefaultOptions();
        return new ChatInfo(options.getModel(), options.getMaxTokens());
    }
}
