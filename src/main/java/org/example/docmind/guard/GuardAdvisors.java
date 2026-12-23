package org.example.docmind.guard;

import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Phase 13: the guardrail advisors, added to every model call (ResilientChat and the tool agent).
 * Order: InputGuardAdvisor -> SafeGuardAdvisor -> (session, RAG, ...) -> ContextMaskingAdvisor -> retry -> model.
 */
@Component
public class GuardAdvisors {

    public static final String REFUSAL = "This request was blocked by a DocMind safety rule.";

    private final List<Advisor> advisors;

    @Autowired
    public GuardAdvisors(@Value("${docmind.guard.blocked-words:}") List<String> blockedWords,
                         @Value("${docmind.guard.max-input-chars:20000}") int maxInputChars) {
        this.advisors = List.of(
                new InputGuardAdvisor(maxInputChars),
                // Spring AI's word filter. Careful: it checks the WHOLE prompt text, system message
                // included, so a blocked word must never appear in our own prompts.
                SafeGuardAdvisor.builder()
                        .sensitiveWords(blockedWords.stream().map(String::strip).filter(w -> !w.isEmpty()).toList())
                        .failureResponse(REFUSAL)
                        .order(InputGuardAdvisor.ORDER + 50)
                        .build(),
                new ContextMaskingAdvisor());
    }

    private GuardAdvisors(List<Advisor> advisors) {
        this.advisors = advisors;
    }

    /** No guardrails, for unit tests of other features. */
    public static GuardAdvisors none() {
        return new GuardAdvisors(List.of());
    }

    public List<Advisor> list() {
        return advisors;
    }
}
