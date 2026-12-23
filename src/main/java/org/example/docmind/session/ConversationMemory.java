package org.example.docmind.session;

import org.example.docmind.common.BadRequestException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Phase 6: gives a request a memory of earlier turns, using the Session API.
 *
 * Models are stateless: each request must carry the whole conversation. The session advisors do that:
 * before the call they load the stored messages of this session and add them to the prompt; after the
 * call they store the new user message and the answer.
 *
 * Compaction keeps it cheap: after more than N turns, only the last M turns are kept.
 */
@Component
public class ConversationMemory {

    /** The HTTP header that names a conversation. */
    public static final String HEADER = "X-Session-Id";

    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final List<Advisor> advisors;

    public ConversationMemory(SessionService sessionService,
                              @Value("${docmind.session.compact-after-turns:20}") int compactAfterTurns,
                              @Value("${docmind.session.keep-last-turns:10}") int keepLastTurns) {
        this.advisors = SessionAdvisors.builder(sessionService)
                .compaction(new TurnCountTrigger(compactAfterTurns),
                        WindowCompactionStrategy.builder().lastTurns(keepLastTurns).build())
                .build();
    }

    /**
     * Adds memory to one request: {@code p -> memory.with(id).apply(p).user("...")}.
     * The session is created on first use.
     */
    public UnaryOperator<ChatClient.ChatClientRequestSpec> with(String sessionId) {
        String id = validId(sessionId);
        return p -> p.advisors(advisors).advisors(SessionAdvisors.session(id));
    }

    /** Session ids come from the client, so check them before they reach the database. */
    public static String validId(String sessionId) {
        if (sessionId == null || !VALID_ID.matcher(sessionId).matches()) {
            throw new BadRequestException("Invalid " + HEADER + ": use 1 to 64 letters, digits, '-' or '_'.");
        }
        return sessionId;
    }
}
