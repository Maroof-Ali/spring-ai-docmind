package org.example.docmind.guard;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Last layer before the model: masks e-mails and phone numbers in everything that is about to be sent,
 * not only what the user typed: RAG chunks pasted into the prompt, earlier turns from memory and
 * tool results. Runs after the RAG and session advisors, before retry and throttle.
 */
public class ContextMaskingAdvisor implements CallAdvisor, StreamAdvisor {

    public static final int ORDER = Integer.MAX_VALUE - 1500;

    @Override
    public String getName() {
        return "DocMindContextMaskingAdvisor";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        return chain.nextCall(mask(request));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> chain.nextStream(mask(request)));
    }

    static ChatClientRequest mask(ChatClientRequest request) {
        Prompt prompt = request.prompt();
        List<Message> masked = prompt.getInstructions().stream().map(ContextMaskingAdvisor::mask).toList();
        return request.mutate().prompt(new Prompt(masked, prompt.getOptions())).build();
    }

    private static Message mask(Message message) {
        return switch (message) {
            case UserMessage user -> user.mutate().text(PiiMasker.mask(user.getText())).build();
            case ToolResponseMessage tool -> ToolResponseMessage.builder()
                    .responses(tool.getResponses().stream()
                            .map(r -> new ToolResponseMessage.ToolResponse(r.id(), r.name(), PiiMasker.mask(r.responseData())))
                            .toList())
                    .metadata(tool.getMetadata())
                    .build();
            default -> message;   // system messages are ours; assistant messages came from the model
        };
    }
}
