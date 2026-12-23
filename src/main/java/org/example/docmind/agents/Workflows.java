package org.example.docmind.agents;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/** Small helpers shared by the workflow services: one prompt in, text or a record out. */
@Component
public class Workflows {

    static final Consumer<ChatClient.EntityParamSpec> JSON_MODE = spec -> spec.useProviderStructuredOutput().validateSchema();

    private final ResilientChat chat;

    public Workflows(ResilientChat chat) {
        this.chat = chat;
    }

    /** One model call that returns text. */
    public String text(String system, String user, double temperature) {
        return chat.send(ModelChoice.LITE, temperature, p -> p.system(system).user(user)).answer();
    }

    /** One model call that returns a record (Gemini JSON mode). */
    public <T> T entity(String system, String user, Class<T> type) {
        T value = chat.call(ModelChoice.LITE, 0.0, p -> p.system(system).user(user), r -> r.entity(type, JSON_MODE)).value();
        if (value == null) {
            throw new org.example.docmind.common.ModelRefusedException("The model returned no result.");
        }
        return value;
    }
}
