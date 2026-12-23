package org.example.docmind.chat;

/** Data of one "chunk" server-sent event: {"text": " world"}. JSON keeps leading spaces and line breaks safe. */
public record StreamChunk(String text) {
}
