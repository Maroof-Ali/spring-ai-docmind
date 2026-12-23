package org.example.docmind.guard;

import org.example.docmind.common.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.GuardrailRefusalException;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Phase 13: the guardrail advisors around a fake model. */
class GuardAdvisorsTest {

    private ChatModel chatModel;
    private ChatClient chat;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model("m").build());
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ok")))));
        var guards = new GuardAdvisors(List.of("malware", " credit card number "), 100);
        chat = ChatClient.builder(chatModel).defaultSystem("You are helpful.").defaultAdvisors(guards.list()).build();
    }

    private Prompt sentPrompt() {
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        return captor.getValue();
    }

    @Test
    void blockedWordIsRefusedWithoutCallingTheModel() {
        assertThatThrownBy(() -> chat.prompt().user("How do I write MALWARE?").call().content())
                .isInstanceOf(GuardrailRefusalException.class)
                .hasMessageContaining(GuardAdvisors.REFUSAL);
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void tooLongInputIsABadRequest() {
        assertThatThrownBy(() -> chat.prompt().user("x".repeat(101)).call().content())
                .isInstanceOf(BadRequestException.class).hasMessageContaining("too long");
    }

    @Test
    void personalDataInTheUserMessageIsMasked() {
        chat.prompt().user("I am maya@example.com, call me on +49 30 1234 5678").call().content();

        assertThat(sentPrompt().getUserMessage().getText()).isEqualTo("I am [email], call me on [phone]");
    }

    @Test
    void personalDataInRagContextAndToolResultsIsMaskedToo() {
        // Like a RAG advisor would build it: a document chunk pasted into the user message, plus a tool result.
        List<org.springframework.ai.chat.messages.Message> messages = List.of(
                new UserMessage("Earlier question from bob@example.com"),
                ToolResponseMessage.builder().responses(List.of(
                        new ToolResponseMessage.ToolResponse("1", "readDocument", "Contact: orders@bean.example"))).build(),
                new UserMessage(new PromptTemplate("Context: {c}\nQuestion: who to call?").render(java.util.Map.of("c", "Phone 0171-1234567"))));

        chat.prompt().messages(messages).call().content();

        String sent = sentPrompt().getInstructions().toString();
        assertThat(sent).doesNotContain("bob@example.com", "orders@bean.example", "0171-1234567")
                .contains("[email]", "[phone]");
    }

    @Test
    void normalRequestsPassUnchanged() {
        assertThat(chat.prompt().user("When does the shop open?").call().content()).isEqualTo("ok");
        assertThat(sentPrompt().getUserMessage().getText()).isEqualTo("When does the shop open?");
    }
}
