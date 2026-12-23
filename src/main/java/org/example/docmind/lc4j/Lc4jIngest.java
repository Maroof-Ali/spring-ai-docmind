package org.example.docmind.lc4j;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.example.docmind.guard.InjectionDetector;
import org.example.docmind.tools.DocsFolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Phase 17: LangChain4j ingestion of docs-sample/ into an in-memory store (gone after a restart).
 * Same rules as phase 8 and 13: skip README.md, quarantine chunks with prompt-injection phrases.
 */
@Service
public class Lc4jIngest {

    private static final Logger log = LoggerFactory.getLogger(Lc4jIngest.class);

    /** Characters, not tokens: about 100 tokens and 15 overlap, like the Spring AI side. */
    static final int CHUNK_CHARS = 400;
    static final int OVERLAP_CHARS = 60;

    public record Result(int files, int segments, int quarantined, long durationMs) {
    }

    private final DocsFolder docs;
    private final EmbeddingModel embeddingModel;
    private final InMemoryEmbeddingStore<TextSegment> store;
    private volatile boolean loaded;

    public Lc4jIngest(DocsFolder docs, @Lazy EmbeddingModel lc4jEmbeddingModel,
                      InMemoryEmbeddingStore<TextSegment> lc4jEmbeddingStore) {
        this.docs = docs;
        this.embeddingModel = lc4jEmbeddingModel;
        this.store = lc4jEmbeddingStore;
    }

    /** Load once, the first time RAG needs it. */
    public void ensureLoaded() {
        if (!loaded) {
            ingest();
        }
    }

    public synchronized Result ingest() {
        long start = System.currentTimeMillis();
        List<Document> documents = new ArrayList<>();
        for (String name : docs.listDocuments()) {
            if (name.equalsIgnoreCase("README.md") || name.contains("/")) {
                continue;
            }
            DocumentParser parser = name.toLowerCase(Locale.ROOT).endsWith(".pdf")
                    ? new ApachePdfBoxDocumentParser() : new TextDocumentParser();
            var path = docs.root().resolve(name);
            if (!Files.isRegularFile(path)) {
                continue;
            }
            documents.add(FileSystemDocumentLoader.loadDocument(path, parser));   // sets metadata "file_name"
        }
        List<TextSegment> segments = DocumentSplitters.recursive(CHUNK_CHARS, OVERLAP_CHARS).splitAll(documents);
        List<TextSegment> safe = segments.stream().filter(s -> InjectionDetector.find(s.text()).isEmpty()).toList();

        store.removeAll();
        if (!safe.isEmpty()) {
            store.addAll(embeddingModel.embedAll(safe).content(), safe);
        }
        loaded = true;
        var result = new Result(documents.size(), safe.size(), segments.size() - safe.size(),
                System.currentTimeMillis() - start);
        log.info("LangChain4j ingest: {}", result);
        return result;
    }
}
