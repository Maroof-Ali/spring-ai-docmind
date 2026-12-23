package org.example.docmind.ingest;

import org.example.docmind.tools.DocsFolder;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The plain text of one document in docs-sample/ (Markdown, text or PDF), cut to a maximum length. */
@Component
public class DocumentText {

    public static final int MAX_CHARS = 6_000;

    private final DocsFolder docs;
    private final IngestService ingestService;

    public DocumentText(DocsFolder docs, IngestService ingestService) {
        this.docs = docs;
        this.ingestService = ingestService;
    }

    /** Names of the documents (README.md left out). */
    public List<String> names() {
        return ingestService.sources();
    }

    public String read(String name) {
        if (!names().contains(name)) {
            throw new org.example.docmind.common.BadRequestException("Unknown document '" + name + "'. Known: " + names());
        }
        var file = docs.resolve(name, Set.of(".md", ".txt", ".pdf"));
        String text = IngestService.clean(IngestService.read(file).stream()
                .map(Document::getText)
                .collect(Collectors.joining("\n\n")));
        return text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS) + "\n[... cut]";
    }
}
