package org.example.docmind.extract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of the extract endpoints: {"text": "..."}. Max 20,000 characters to protect the free quota. */
public record ExtractRequest(@NotBlank @Size(max = 20_000) String text) {
}
