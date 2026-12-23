package org.example.docmind.ingest;

import org.example.docmind.guard.InjectionDetector;
import org.example.docmind.tools.DocsFolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Phase 8: read docs-sample/, split into chunks, embed them (local ONNX model) and store them.
 *
 * Read -> split -> embed -> store is the "ETL" part of RAG:
 * - Read: PagePdfDocumentReader (one Document per PDF page), MarkdownDocumentReader (per section), TextReader.
 * - Split: TokenTextSplitter cuts long texts into chunks of about chunk-size tokens with some overlap.
 * - Embed + store: vectorStore.add(...) calls the EmbeddingModel for each chunk and keeps the vectors.
 *
 * Re-running never duplicates: a manifest file remembers each file's hash and its chunk ids.
 * Unchanged files are skipped, changed files are replaced, removed files are deleted.
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);

    /** Metadata keys on every chunk. */
    public static final String SOURCE = "source";
    public static final String PAGE = "page";

    /** The README explains the folder rules; it is not a document to answer questions from. */
    private static final String README = "README.md";

    /**
     * @param quarantined chunks that look like prompt injection: they were NOT stored (phase 13)
     */
    public record Result(int filesRead, int filesSkipped, int filesRemoved, int chunksAdded,
                         List<Quarantined> quarantined, long durationMs) {
    }

    /** A chunk left out because it contains instructions aimed at an AI. */
    public record Quarantined(String source, List<String> phrases, String preview) {
    }

    /** What we remember per file: content hash and the ids of its chunks. */
    record ManifestEntry(String sha256, List<String> chunkIds) {
    }

    private final DocsFolder docs;
    private final VectorStore vectorStore;
    private final JsonMapper jsonMapper;
    private final TokenTextSplitter splitter;
    private final Path vectorFile;
    private final Path manifestFile;
    /** Part of every file's fingerprint: new chunk settings must re-ingest all files. */
    private final String settings;

    public IngestService(DocsFolder docs, VectorStore vectorStore, JsonMapper jsonMapper,
                         @Value("${docmind.vector-store.file:data/vectors.json}") String vectorFile,
                         @Value("${docmind.vector-store.manifest:}") String manifest,
                         @Value("${docmind.ingest.chunk-size:100}") int chunkSize,
                         @Value("${docmind.ingest.chunk-overlap:15}") int chunkOverlap) {
        this.docs = docs;
        this.vectorStore = vectorStore;
        this.jsonMapper = jsonMapper;
        this.vectorFile = Path.of(vectorFile);
        // One manifest per store: switching to pgvector must not skip files that are only in vectors.json.
        this.manifestFile = manifest.isBlank() ? this.vectorFile.resolveSibling("ingested.json") : Path.of(manifest);
        this.settings = "chunk=" + chunkSize + "/" + chunkOverlap + ",headers,guard";
        this.splitter = TokenTextSplitter.builder()
                .withChunkSize(chunkSize)
                .withChunkOverlap(chunkOverlap)
                .withMinChunkSizeChars(100)
                .withMinChunkLengthToEmbed(10)
                .build();
    }

    /** Documents that can be ingested (README.md is left out). */
    public List<String> sources() {
        return docs.listDocuments().stream().filter(s -> !s.equals(README)).toList();
    }

    /** synchronized: two ingests at the same time would mix up the manifest. */
    public synchronized Result ingestAll() {
        long start = System.currentTimeMillis();
        Map<String, ManifestEntry> manifest = loadManifest();
        Map<String, ManifestEntry> updated = new LinkedHashMap<>();
        int read = 0, skipped = 0, removed = 0, chunks = 0;
        List<Quarantined> quarantined = new ArrayList<>();

        for (String source : docs.listDocuments()) {
            if (source.equals(README)) {
                continue;
            }
            Path file = docs.resolve(source, java.util.Set.of(".md", ".txt", ".pdf"));
            String hash = sha256(file) + "|" + settings;
            ManifestEntry old = manifest.get(source);
            if (old != null && old.sha256().equals(hash) && stillStored(source, old)) {
                updated.put(source, old);
                skipped++;
                continue;
            }
            if (old != null) {
                vectorStore.delete(old.chunkIds());
            }
            List<Document> pieces = new ArrayList<>();
            for (Document piece : chunk(source, file)) {
                // Phase 13: a chunk that talks to the AI ("ignore previous instructions...") is not stored.
                var phrases = InjectionDetector.find(piece.getText());
                if (phrases.isEmpty()) {
                    pieces.add(piece);
                } else {
                    log.warn("Quarantined a chunk of {}: looks like prompt injection {}", source, phrases);
                    quarantined.add(new Quarantined(source, phrases,
                            piece.getText().length() > 120 ? piece.getText().substring(0, 120) + "..." : piece.getText()));
                }
            }
            vectorStore.add(pieces);
            updated.put(source, new ManifestEntry(hash, pieces.stream().map(Document::getId).toList()));
            log.info("Ingested {}: {} chunks", source, pieces.size());
            read++;
            chunks += pieces.size();
        }

        // Files that are gone from the folder: remove their chunks too.
        for (var entry : manifest.entrySet()) {
            if (!updated.containsKey(entry.getKey())) {
                vectorStore.delete(entry.getValue().chunkIds());
                log.info("Removed {} (file no longer exists)", entry.getKey());
                removed++;
            }
        }

        save(updated);
        var result = new Result(read, skipped, removed, chunks, quarantined, System.currentTimeMillis() - start);
        log.info("Ingest done: {}", result);
        return result;
    }

    /** Read one file, split it, and give every chunk a stable id and the source/page metadata. */
    List<Document> chunk(String source, Path file) {
        List<Document> pages = read(file);
        List<Document> split = splitter.apply(pages);
        List<Document> result = new ArrayList<>();
        for (int i = 0; i < split.size(); i++) {
            Document piece = split.get(i);
            Map<String, Object> metadata = new HashMap<>();
            metadata.put(SOURCE, source);
            Object page = piece.getMetadata().get(PagePdfDocumentReader.METADATA_START_PAGE_NUMBER);
            if (page != null) {
                metadata.put(PAGE, page);
            }
            String text = clean(piece.getText());
            Object title = piece.getMetadata().get("title");
            if (title != null) {
                metadata.put("section", title);
                // "Chunk header": the Markdown reader keeps the heading only in metadata, and metadata is
                // not embedded. Without it, "What are the cleaning rules?" missed the "Cleaning" section.
                text = title + "\n" + text;
            }
            // Stable id: the same file and position always gives the same id.
            String id = UUID.nameUUIDFromBytes((source + "#" + i).getBytes(StandardCharsets.UTF_8)).toString();
            result.add(Document.builder().id(id).text(text).metadata(metadata).build());
        }
        return result;
    }

    /**
     * PDF text keeps the page layout as runs of spaces ("Acme     Coffee"). That adds noise to the
     * embedding and lowered the search score, so collapse spaces and blank lines.
     */
    static String clean(String text) {
        return text.replaceAll("[ \\t\\x0B\\f]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
    }

    static List<Document> read(Path file) {
        var resource = new FileSystemResource(file);
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".pdf")) {
            return new PagePdfDocumentReader(resource).get();
        }
        if (name.endsWith(".md")) {
            return new MarkdownDocumentReader(resource, MarkdownDocumentReaderConfig.defaultConfig()).get();
        }
        return new TextReader(resource).get();
    }

    /**
     * The manifest says "already ingested", but is it really in the store? A new database, a wiped
     * Docker volume or a deleted vectors.json would otherwise never be filled again.
     * One local search with a filter on the source (no API call).
     */
    private boolean stillStored(String source, ManifestEntry entry) {
        if (entry.chunkIds().isEmpty()) {
            return true;
        }
        var request = SearchRequest.builder().query(source).topK(1).similarityThresholdAll()
                .filterExpression(new FilterExpressionBuilder().eq(SOURCE, source).build())
                .build();
        boolean found = !vectorStore.similaritySearch(request).isEmpty();
        if (!found) {
            log.info("{} is in the manifest but not in the vector store: ingesting it again", source);
        }
        return found;
    }

    private Map<String, ManifestEntry> loadManifest() {
        if (!Files.isRegularFile(manifestFile)) {
            return Map.of();
        }
        var type = jsonMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, ManifestEntry.class);
        return jsonMapper.readValue(manifestFile.toFile(), type);
    }

    private void save(Map<String, ManifestEntry> manifest) {
        try {
            Files.createDirectories(vectorFile.toAbsolutePath().getParent());
            if (vectorStore instanceof SimpleVectorStore simple) {
                simple.save(vectorFile.toFile());   // a database (pgvector) saves by itself
            }
            jsonMapper.writerWithDefaultPrettyPrinter().writeValue(manifestFile.toFile(), manifest);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String sha256(Path file) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
            return HexFormat.of().formatHex(digest);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
