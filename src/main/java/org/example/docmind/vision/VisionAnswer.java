package org.example.docmind.vision;

/** The answer plus what it cost: an image or PDF is turned into many input tokens. */
public record VisionAnswer(String answer, String model, String fileType, long fileBytes,
                           Integer promptTokens, Integer completionTokens) {
}
