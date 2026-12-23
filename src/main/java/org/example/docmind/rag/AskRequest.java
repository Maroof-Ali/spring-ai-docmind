package org.example.docmind.rag;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param question the question about the documents
 * @param source   optional: only search this file (e.g. "acme-opening-hours.pdf")
 */
public record AskRequest(@NotBlank @Size(max = 2000) String question,
                         @Size(max = 200) String source) {
}
