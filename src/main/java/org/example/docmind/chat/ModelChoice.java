package org.example.docmind.chat;

import org.example.docmind.common.BadRequestException;
import org.example.docmind.config.ModelProperties;

import java.util.Locale;

/** Which model a request wants: ?model=lite (default) or ?model=flash. */
public enum ModelChoice {
    LITE,
    FLASH;

    /** Turn the ?model= text into a choice. Empty means LITE. Anything else is a 400. */
    public static ModelChoice parse(String value) {
        if (value == null || value.isBlank()) {
            return LITE;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "lite" -> LITE;
            case "flash" -> FLASH;
            default -> throw new BadRequestException("Unknown model '" + value + "'. Use 'lite' or 'flash'.");
        };
    }

    /** The real model name, read from application.yaml. */
    public String modelName(ModelProperties.Models models) {
        return this == FLASH ? models.flash() : models.lite();
    }
}
