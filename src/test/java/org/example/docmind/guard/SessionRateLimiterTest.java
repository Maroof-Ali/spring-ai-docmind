package org.example.docmind.guard;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class SessionRateLimiterTest {

    @Test
    void blocksASessionAfterTheLimitButNotOthers() throws Exception {
        var limiter = new SessionRateLimiter(3);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allow("a")).isTrue();
        }
        assertThat(limiter.allow("a")).isFalse();
        assertThat(limiter.allow("b")).isTrue();
    }

    @Test
    void answersWithAJson429() throws Exception {
        var limiter = new SessionRateLimiter(1);
        var request = new MockHttpServletRequest("GET", "/api/chat");
        request.addHeader("X-Session-Id", "s1");
        assertThat(limiter.preHandle(request, new MockHttpServletResponse(), null)).isTrue();

        var response = new MockHttpServletResponse();
        assertThat(limiter.preHandle(request, response, null)).isFalse();

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentAsString()).contains("\"status\":429").contains("Too many requests");
    }

    @Test
    void requestsWithoutASessionAreNotCountedHere() throws Exception {
        var limiter = new SessionRateLimiter(1);
        var request = new MockHttpServletRequest("GET", "/api/chat");
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.preHandle(request, new MockHttpServletResponse(), null)).isTrue();
        }
    }
}
