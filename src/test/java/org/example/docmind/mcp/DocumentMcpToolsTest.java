package org.example.docmind.mcp;

import org.example.docmind.common.FakeEmbeddingModel;
import org.example.docmind.ingest.IngestService;
import org.example.docmind.tools.DocsFolder;
import org.example.docmind.tools.FileTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phase 11: the MCP tool methods. Their arguments come from another program's model: check them. */
class DocumentMcpToolsTest {

    @TempDir
    Path temp;

    private DocumentMcpTools tools;

    @BeforeEach
    void setUp() throws Exception {
        Path docs = Files.createDirectories(temp.resolve("docs"));
        Files.writeString(docs.resolve("guide.md"), "# Guide\nThe first aid kit is under the till.");
        var store = SimpleVectorStore.builder(new FakeEmbeddingModel()).build();
        for (int i = 0; i < 15; i++) {
            store.add(List.of(new Document("first aid note " + i, Map.of(IngestService.SOURCE, "guide.md"))));
        }
        tools = new DocumentMcpTools(new FileTools(new DocsFolder(docs.toString())), store);
    }

    @Test
    void searchReturnsAtMostTenHits() {
        assertThat(tools.searchDocuments("first aid", 500)).hasSize(DocumentMcpTools.MAX_RESULTS);
        assertThat(tools.searchDocuments("first aid", null)).hasSize(4);
        assertThat(tools.searchDocuments("first aid", -3)).hasSize(1);
        assertThat(tools.searchDocuments("first aid", 1).getFirst().source()).isEqualTo("guide.md");
    }

    @Test
    void searchRejectsEmptyOrHugeQueries() {
        assertThatThrownBy(() -> tools.searchDocuments(" ", 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.searchDocuments("x".repeat(501), 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readUsesThePathGuard() {
        assertThat(tools.readDocument("guide.md")).contains("under the till");
        assertThatThrownBy(() -> tools.readDocument("../../etc/passwd")).hasMessageContaining("'..'");
        assertThat(tools.listDocuments()).containsExactly("guide.md");
    }
}
