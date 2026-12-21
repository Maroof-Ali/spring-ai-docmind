package org.example.docmind.chat;

/** JSON body for /api/chat/info: which model answers by default. */
public record ChatInfo(String model, Integer maxOutputTokens) {
}
