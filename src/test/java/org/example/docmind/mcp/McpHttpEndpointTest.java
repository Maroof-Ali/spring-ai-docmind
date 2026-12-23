package org.example.docmind.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 11: the MCP server inside the web app (Streamable HTTP, protocol MODERN = MCP 2026-07-28).
 * MODERN has no handshake: every request says its protocol version and method in headers and in _meta.
 */
@SpringBootTest
@AutoConfigureMockMvc
class McpHttpEndpointTest {

    private static final String META = """
            "_meta": {"io.modelcontextprotocol/protocolVersion": "2026-07-28",
                      "io.modelcontextprotocol/clientInfo": {"name": "test", "version": "1"},
                      "io.modelcontextprotocol/clientCapabilities": {}}""";

    @Autowired
    MockMvc mvc;

    @Test
    void listsTheThreeDocumentTools() throws Exception {
        mvc.perform(post("/mcp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .header("MCP-Protocol-Version", "2026-07-28")
                        .header("Mcp-Method", "tools/list")
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{" + META + "}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[*].name").value(containsInAnyOrder("searchDocuments", "listDocuments", "readDocument")))
                .andExpect(jsonPath("$.result.tools[0].annotations.readOnlyHint").value(true));
    }

    @Test
    void oldClientsWithoutTheVersionHeaderGetAClearError() throws Exception {
        mvc.perform(post("/mcp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").exists());
    }
}
