package org.example.docmind.chat;

/** Data of a "failure" server-sent event: {"status": 429, "message": "Free tier limit reached..."} */
public record StreamFailure(int status, String message) {
}
