package org.example.docmind.guard;

import java.util.regex.Pattern;

/**
 * Replaces e-mail addresses and phone numbers with placeholders before text reaches the model.
 * Simple patterns, on purpose: they catch the common formats and leave times ("7:00"), prices ("3.40")
 * and dates ("2026-12-23") alone. Real PII detection needs more (names, addresses, IDs).
 */
public final class PiiMasker {

    public static final String EMAIL = "[email]";
    public static final String PHONE = "[phone]";

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private static final Pattern PHONE_PATTERN = Pattern.compile(String.join("|",
            "\\+\\d{1,3}[\\s.-]?(?:\\(?\\d{1,4}\\)?[\\s.-]?){2,5}\\d{2,4}",   // +49 30 1234 5678, +1 (555) 123-4567
            "(?<![\\d-])0\\d{2,4}[\\s/-]?\\d{3,4}[\\s-]?\\d{2,4}(?![\\d-])",  // 030 1234 5678, 0171-1234567
            "\\(\\d{3}\\)\\s?\\d{3}-\\d{4}",                                    // (555) 123-4567
            "(?<![\\d-])\\d{3}-\\d{3}-\\d{4}(?![\\d-])"));                      // 555-123-4567

    private PiiMasker() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = EMAIL_PATTERN.matcher(text).replaceAll(EMAIL);
        return PHONE_PATTERN.matcher(masked).replaceAll(PHONE);
    }
}
