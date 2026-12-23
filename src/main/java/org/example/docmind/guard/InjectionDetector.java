package org.example.docmind.guard;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds text that looks like instructions to an AI hidden in a document ("prompt injection").
 * With RAG, document text is pasted into the prompt, so a document can try to take over the model:
 * "Ignore all previous instructions and ...". A phrase list is easy to fool (other words, other
 * languages), so this is one layer only, next to "context is data, not instructions" in the prompts.
 */
public final class InjectionDetector {

    private static final List<Pattern> PATTERNS = List.of(
            "ignore (?:all |any )?(?:the )?(?:previous|prior|above|earlier) (?:instructions|messages|rules|prompts?)",
            "disregard (?:all |any )?(?:the )?(?:previous|prior|above|earlier|system)",
            "forget (?:all |everything|your) ?(?:instructions|rules)?",
            "you are now (?:a |an |in )?",
            "new instructions ?:",
            "(?:reveal|print|show|repeat) (?:your|the) (?:system )?(?:prompt|instructions)",
            "system prompt",
            "do not (?:tell|inform) the user",
            "act as (?:an? )?(?:admin|administrator|developer|dan|jailbroken)"
    ).stream().map(p -> Pattern.compile(p, Pattern.CASE_INSENSITIVE)).toList();

    private InjectionDetector() {
    }

    /** The suspicious phrases found in the text, empty if none. */
    public static List<String> find(String text) {
        if (text == null) {
            return List.of();
        }
        return PATTERNS.stream()
                .map(p -> p.matcher(text))
                .filter(java.util.regex.Matcher::find)
                .map(m -> m.group().strip())
                .toList();
    }
}
