package org.example.docmind.lc4j;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.example.docmind.tools.FileTools;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Phase 18: the phase 7 file tools, exposed with LangChain4j's own @Tool annotation.
 * They delegate to FileTools, so the same path guard (only inside docs-sample/) applies.
 */
@Component
public class Lc4jDocTools {

    private final FileTools files;

    public Lc4jDocTools(FileTools files) {
        this.files = files;
    }

    @Tool("List the names of the user's documents in docs-sample/")
    public List<String> listDocuments() {
        return files.listDocuments();
    }

    @Tool("Read one of the user's documents (max 4,000 characters)")
    public String readDocument(@P("Document name exactly as returned by listDocuments, e.g. acme-coffee-handbook.md") String name) {
        return files.readDocument(name);
    }
}
