package org.example.docmind.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * Wraps a tool and logs every call: name, arguments (as the model sent them), duration and result size.
 * A wrapper ("decorator") keeps logging out of the tool classes.
 */
public class LoggingToolCallback implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(LoggingToolCallback.class);
    private static final int MAX_LOGGED_ARGS = 300;

    private final ToolCallback delegate;

    public LoggingToolCallback(ToolCallback delegate) {
        this.delegate = delegate;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        String name = getToolDefinition().name();
        long start = System.nanoTime();
        try {
            String result = toolContext == null ? delegate.call(toolInput) : delegate.call(toolInput, toolContext);
            log.info("Tool call {} args={} took {} ms, result {} chars",
                    name, shorten(toolInput), millisSince(start), result == null ? 0 : result.length());
            return result;
        } catch (RuntimeException ex) {
            log.warn("Tool call {} args={} failed after {} ms: {}", name, shorten(toolInput), millisSince(start), ex.getMessage());
            throw ex;
        }
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static String shorten(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_LOGGED_ARGS ? text : text.substring(0, MAX_LOGGED_ARGS) + "...";
    }
}
