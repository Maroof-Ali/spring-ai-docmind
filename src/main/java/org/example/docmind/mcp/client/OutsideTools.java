package org.example.docmind.mcp.client;

import org.example.docmind.tools.LoggingToolCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.mcp.modern.client.SyncModernMcpToolCallback;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Phase 12: the tools that outside MCP servers offer us, and the rules for trusting them.
 *
 * Spring AI's MCP client connects to the servers in spring.ai.mcp.client.* and turns every tool they
 * offer into a normal ToolCallback (bean SyncMcpToolCallbackProvider). An outside server can offer
 * anything, and can change its tools at any time. So we decide:
 * 1. Allowlist: only tool names in docmind.mcp-client.allowed-tools reach our model.
 * 2. Size cap: a tool result is cut to max-result-chars (it becomes input tokens).
 * 3. Logging: every call is logged with arguments and duration.
 */
@Component
public class OutsideTools {

    private static final Logger log = LoggerFactory.getLogger(OutsideTools.class);

    public record ToolInfo(String name, String originalName, String description, boolean allowed) {
    }

    private final ObjectProvider<SyncMcpToolCallbackProvider> provider;
    private final Set<String> allowed;
    private final int maxResultChars;

    public OutsideTools(ObjectProvider<SyncMcpToolCallbackProvider> provider,
                        @Value("${docmind.mcp-client.allowed-tools:}") Set<String> allowed,
                        @Value("${docmind.mcp-client.max-result-chars:4000}") int maxResultChars) {
        this.provider = provider;
        this.allowed = allowed;
        this.maxResultChars = maxResultChars;
    }

    /** Everything the connected servers offer right now, and whether we allow it. */
    public List<ToolInfo> describe() {
        return offered().stream()
                .map(t -> new ToolInfo(t.getToolDefinition().name(), originalName(t),
                        t.getToolDefinition().description(), allowed.contains(originalName(t))))
                .toList();
    }

    /** The allowed tools, wrapped with a size cap and logging. Empty if no server is reachable. */
    public List<ToolCallback> allowedTools() {
        return offered().stream()
                .filter(t -> allowed.contains(originalName(t)))
                .<ToolCallback>map(t -> new LoggingToolCallback(new Capped(t, maxResultChars)))
                .toList();
    }

    private List<ToolCallback> offered() {
        var mcp = provider.getIfAvailable();
        if (mcp == null) {
            return List.of();
        }
        try {
            return Arrays.asList(mcp.getToolCallbacks());
        } catch (RuntimeException e) {
            // A server that is down must not break DocMind: log it and carry on without its tools.
            log.warn("Could not get the tools from the MCP servers: {}", e.getMessage());
            return List.of();
        }
    }

    /** The tool's own name on its server. Spring AI may add a prefix to avoid clashes between servers. */
    static String originalName(ToolCallback tool) {
        return tool instanceof SyncModernMcpToolCallback modern ? modern.getOriginalToolName() : tool.getToolDefinition().name();
    }

    /** Cuts long results. */
    record Capped(ToolCallback delegate, int maxChars) implements ToolCallback {

        @Override
        public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public String call(String toolInput) {
            return cap(delegate.call(toolInput));
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            return cap(delegate.call(toolInput, toolContext));
        }

        private String cap(String result) {
            return result == null || result.length() <= maxChars ? result
                    : result.substring(0, maxChars) + "\n[... cut after " + maxChars + " characters]";
        }
    }
}
