package org.example.docmind.ingest;

/** One search result: which file and page, how similar (0 to 1), and the chunk text. */
public record SearchHit(String source, Object page, double score, String text) {
}
