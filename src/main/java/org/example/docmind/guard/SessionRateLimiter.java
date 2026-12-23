package org.example.docmind.guard;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.example.docmind.session.ConversationMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limit per conversation (X-Session-Id): at most N requests per minute, counted in memory.
 * One noisy conversation cannot use up the whole free quota. Requests without the header are
 * covered by the global ThrottleAdvisor (phase 10).
 */
@Component
public class SessionRateLimiter implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(SessionRateLimiter.class);
    private static final int MAX_TRACKED_SESSIONS = 10_000;

    /** A fixed one-minute window: when it started and how many requests it has seen. */
    private record Window(long minute, int count) {
    }

    private final int perMinute;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public SessionRateLimiter(@Value("${docmind.guard.session-requests-per-minute:10}") int perMinute) {
        this.perMinute = perMinute;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String session = request.getHeader(ConversationMemory.HEADER);
        if (session == null || session.isBlank()) {
            return true;
        }
        if (!allow(session.length() > 64 ? session.substring(0, 64) : session)) {
            log.warn("Session {} is over {} requests per minute", session, perMinute);
            response.setStatus(429);
            response.setContentType("application/json");
            response.getWriter().write("""
                    {"status":429,"error":"Too Many Requests","message":"Too many requests in this conversation. Wait a minute.","path":"%s"}"""
                    .formatted(request.getRequestURI().replace("\"", "")));
            return false;
        }
        return true;
    }

    boolean allow(String session) {
        long minute = Instant.now().getEpochSecond() / 60;
        if (windows.size() > MAX_TRACKED_SESSIONS) {
            windows.values().removeIf(w -> w.minute() < minute);   // forget old windows so memory stays small
        }
        Window window = windows.compute(session, (id, w) ->
                w == null || w.minute() != minute ? new Window(minute, 1) : new Window(minute, w.count() + 1));
        return window.count() <= perMinute;
    }
}
