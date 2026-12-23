package org.example.docmind.guard;

import org.example.docmind.common.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.GuardrailRefusalException;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.model.GuardrailRefusal;
import reactor.core.publisher.Flux;

/**
 * First layer, runs before every other advisor (also before the session advisors, so memory never
 * stores what this layer removes):
 * 1. The user's text may not be longer than max-input-chars (400 Bad Request).
 * 2. E-mail addresses and phone numbers in the user's text are masked.
 * 3. Spring AI's SafeGuardAdvisor (next in the chain) checks the blocked words. It does not throw,
 *    it answers with a "refusal". We turn that refusal into GuardrailRefusalException, so every
 *    endpoint returns the same clean 422.
 */
public class InputGuardAdvisor implements CallAdvisor, StreamAdvisor {

    private static final Logger log = LoggerFactory.getLogger(InputGuardAdvisor.class);
    public static final int ORDER = Integer.MIN_VALUE + 100;

    private final int maxInputChars;

    public InputGuardAdvisor(int maxInputChars) {
        this.maxInputChars = maxInputChars;
    }

    @Override
    public String getName() {
        return "DocMindInputGuardAdvisor";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        var response = chain.nextCall(check(request));
        if (response.chatResponse() != null && GuardrailRefusal.isRefusal(response.chatResponse())) {
            throw new GuardrailRefusalException(response);
        }
        return response;
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> chain.nextStream(check(request)))
                .map(response -> {
                    if (response.chatResponse() != null && GuardrailRefusal.isRefusal(response.chatResponse())) {
                        throw new GuardrailRefusalException(response);
                    }
                    return response;
                });
    }

    private ChatClientRequest check(ChatClientRequest request) {
        var user = request.prompt().getUserMessage();
        String text = user.getText() == null ? "" : user.getText();
        if (text.length() > maxInputChars) {
            throw new BadRequestException("The message is too long (" + text.length() + " characters, max " + maxInputChars + ").");
        }
        String masked = PiiMasker.mask(text);
        if (masked.equals(text)) {
            return request;
        }
        log.info("Masked personal data in the user's message before sending it to the model");
        return request.mutate().prompt(request.prompt().augmentUserMessage(masked)).build();
    }
}
