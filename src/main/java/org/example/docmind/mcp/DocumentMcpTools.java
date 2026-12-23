package org.example.docmind.mcp;

import org.example.docmind.ingest.IngestService;
import org.example.docmind.tools.FileTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Phase 11: DocMind's document tools, offered to any MCP client (Claude Desktop, IDEs, other agents).
 *
 * MCP (Model Context Protocol) is a standard way for an AI app to find and call tools that live in
 * another program. Here DocMind is the server: the client's model decides to call these methods.
 * The code reuses phase 7 (FileTools, with the path guard) and phase 8 (the vector store).
 * No Gemini call happens here: search uses the local embedding model.
 */
@Component
public class DocumentMcpTools {

    private static final Logger log = LoggerFactory.getLogger(DocumentMcpTools.class);
    static final int MAX_RESULTS = 10;

    public record Hit(String source, Object page, double score, String text) {
    }

    private final FileTools fileTools;
    private final VectorStore vectorStore;

    public DocumentMcpTools(FileTools fileTools, VectorStore vectorStore) {
        this.fileTools = fileTools;
        this.vectorStore = vectorStore;
    }

    @McpTool(name = "searchDocuments",
            description = "Semantic search in the DocMind documents (a made-up coffee shop's handbook and price list). "
                    + "Returns the most similar text chunks with file name, page and a similarity score from 0 to 1.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public List<Hit> searchDocuments(
            @McpToolParam(description = "What to look for, in plain words") String query,
            @McpToolParam(description = "How many chunks to return, 1 to 10 (default 4)", required = false) Integer k) {
        // Arguments come from another program's model: check them.
        if (query == null || query.isBlank() || query.length() > 500) {
            throw new IllegalArgumentException("query must be 1 to 500 characters");
        }
        int topK = k == null ? 4 : Math.clamp(k, 1, MAX_RESULTS);
        log.info("MCP searchDocuments query='{}' k={}", query, topK);
        return vectorStore.similaritySearch(SearchRequest.builder().query(query).topK(topK).build()).stream()
                .map(d -> new Hit(String.valueOf(d.getMetadata().get(IngestService.SOURCE)),
                        d.getMetadata().get(IngestService.PAGE),
                        d.getScore() == null ? 0 : Math.round(d.getScore() * 1000) / 1000.0,
                        d.getText()))
                .toList();
    }

    @McpTool(name = "listDocuments",
            description = "Lists the files in the DocMind documents folder (relative paths).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public List<String> listDocuments() {
        log.info("MCP listDocuments");
        return fileTools.listDocuments();
    }

    @McpTool(name = "readDocument",
            description = "Reads a Markdown or text document from the DocMind documents folder (max 4000 characters). "
                    + "Use a name from listDocuments. PDFs cannot be read with this tool; use searchDocuments.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public String readDocument(@McpToolParam(description = "File name from listDocuments, e.g. acme-coffee-handbook.md") String name) {
        log.info("MCP readDocument name='{}'", name);
        return fileTools.readDocument(name);   // phase 7 path guard: no '..', no absolute paths, no symlinks out
    }
}
