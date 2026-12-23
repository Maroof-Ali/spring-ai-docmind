package org.example.docmind.vision;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.common.BadRequestException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;

/**
 * Phase 5: send an image or a PDF to the model together with a question.
 * The file goes inside the user message as "media" next to the text.
 */
@Service
public class VisionService {

    private final ResilientChat resilientChat;

    public VisionService(ResilientChat resilientChat) {
        this.resilientChat = resilientChat;
    }

    /**
     * @param expectImage true for /describe (images only), false for /pdf (PDF only)
     */
    public VisionAnswer ask(byte[] bytes, String question, boolean expectImage, ModelChoice model) {
        if (bytes.length == 0) {
            throw new BadRequestException("The file is empty.");
        }
        FileType type = FileType.detect(bytes);
        if (expectImage != type.isImage()) {
            throw new BadRequestException(expectImage
                    ? "This endpoint needs an image (PNG, JPEG or WEBP). Use /api/vision/pdf for PDFs."
                    : "This endpoint needs a PDF. Use /api/vision/describe for images.");
        }

        var resource = new ByteArrayResource(bytes);
        var answer = resilientChat.call(model, null,
                p -> p.user(u -> u.text(question).media(type.mimeType(), resource)),
                ChatClient.CallResponseSpec::chatResponse);

        var response = answer.value();
        var usage = response.getMetadata().getUsage();
        return new VisionAnswer(
                response.getResult().getOutput().getText(),
                answer.model(),
                type.name(),
                bytes.length,
                usage == null ? null : usage.getPromptTokens(),
                usage == null ? null : usage.getCompletionTokens());
    }
}
