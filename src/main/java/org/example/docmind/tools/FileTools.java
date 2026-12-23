package org.example.docmind.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

/** Read-only access to the documents in docs-sample/, behind the path guard in {@link DocsFolder}. */
@Component
public class FileTools {

    /** Keep tool results small: they go back to the model as input tokens. */
    static final int MAX_CHARS = 4_000;

    private final DocsFolder docs;

    public FileTools(DocsFolder docs) {
        this.docs = docs;
    }

    @Tool(description = "List the names of the user's documents (Markdown, text and PDF files).")
    public List<String> listDocuments() {
        return docs.listDocuments();
    }

    @Tool(description = "Read the text of one Markdown or text document. Returns at most 4000 characters.")
    public String readDocument(@ToolParam(description = "Document name exactly as returned by listDocuments, e.g. acme-coffee-handbook.md")
                               String name) {
        var path = docs.resolve(name, DocsFolder.TEXT_EXTENSIONS);
        try {
            String text = Files.readString(path);
            return text.length() <= MAX_CHARS
                    ? text
                    : text.substring(0, MAX_CHARS) + "\n[... cut after " + MAX_CHARS + " characters]";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
