package org.example.docmind.mcp.client;

import org.example.docmind.chat.ChatTestConfig;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.GeminiErrorTranslator;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Phase 12: trusting outside MCP tools: allowlist, size cap, a server that is down. */
class OutsideToolsTest {

    /** A stand-in for a tool that came from an MCP server. */
    record FakeTool(String name, String result, List<String> calls) implements ToolCallback {
        @Override
        public ToolDefinition getToolDefinition() {
            return ToolDefinition.builder().name(name).description(name).inputSchema("{\"type\":\"object\"}").build();
        }

        @Override
        public String call(String toolInput) {
            calls.add(name + " " + toolInput);
            return result;
        }
    }

    private final List<String> calls = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private OutsideTools outsideTools(ToolCallback... offered) {
        var mcp = mock(SyncMcpToolCallbackProvider.class);
        when(mcp.getToolCallbacks()).thenReturn(offered);
        ObjectProvider<SyncMcpToolCallbackProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mcp);
        return new OutsideTools(provider, Set.of("checkStock"), 20);
    }

    @Test
    void onlyAllowedToolsReachTheModel() {
        var tools = outsideTools(new FakeTool("checkStock", "6 bags", calls), new FakeTool("placeOrder", "ordered!", calls));

        assertThat(tools.allowedTools()).extracting(t -> t.getToolDefinition().name()).containsExactly("checkStock");
        assertThat(tools.describe()).extracting(OutsideTools.ToolInfo::name, OutsideTools.ToolInfo::allowed)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("checkStock", true),
                        org.assertj.core.groups.Tuple.tuple("placeOrder", false));
    }

    @Test
    void longResultsAreCut() {
        var tools = outsideTools(new FakeTool("checkStock", "x".repeat(100), calls));

        String result = tools.allowedTools().getFirst().call("{}");

        assertThat(result).startsWith("x".repeat(20)).contains("cut after 20 characters").hasSizeLessThan(60);
    }

    @SuppressWarnings("unchecked")
    @Test
    void aServerThatIsDownGivesNoToolsInsteadOfAnError() {
        var mcp = mock(SyncMcpToolCallbackProvider.class);
        when(mcp.getToolCallbacks()).thenThrow(new IllegalStateException("connection refused"));
        ObjectProvider<SyncMcpToolCallbackProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mcp);

        assertThat(new OutsideTools(provider, Set.of("checkStock"), 20).allowedTools()).isEmpty();
    }

    @Test
    void chatRunsTheOutsideToolAutomaticallyAndAnswers() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().model("gemini-3.5-flash-lite").build());
        var toolCall = AssistantMessage.builder().content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("c1", "function", "checkStock", "{\"product\":\"decaf\"}"))).build();
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(toolCall))))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Yes, 6 bags.")))));
        var retry = new RetryAdvisor(new AiFailureResolver(List.of(new GeminiErrorTranslator())), ChatTestConfig.PROPERTIES);
        var chat = new ResilientChat(ChatClient.builder(chatModel).build(), retry,
                new ThrottleAdvisor(2, 1000, Duration.ofSeconds(5)), ChatTestConfig.PROPERTIES);
        var controller = new OutsideToolsController(outsideTools(new FakeTool("checkStock", "6 bags", calls)), chat);

        var response = controller.chat(new OutsideToolsController.ChatRequest("Is decaf in stock?"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((OutsideToolsController.ChatResponse) response.getBody()).answer()).isEqualTo("Yes, 6 bags.");
        assertThat(calls).containsExactly("checkStock {\"product\":\"decaf\"}");
    }

    @SuppressWarnings("unchecked")
    @Test
    void chatWithoutAnyServerIsAClean503() {
        ObjectProvider<SyncMcpToolCallbackProvider> none = mock(ObjectProvider.class);
        var controller = new OutsideToolsController(new OutsideTools(none, Set.of("checkStock"), 20), mock(ResilientChat.class));

        var response = controller.chat(new OutsideToolsController.ChatRequest("hi"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
