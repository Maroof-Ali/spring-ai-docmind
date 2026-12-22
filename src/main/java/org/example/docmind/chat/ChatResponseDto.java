package org.example.docmind.chat;

/** JSON body for a chat answer: {"answer": "...", "model": "gemini-3.5-flash-lite"} */
public record ChatResponseDto(String answer, String model) {
}
