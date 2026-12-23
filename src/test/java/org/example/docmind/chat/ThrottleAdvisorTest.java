package org.example.docmind.chat;

import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.common.LocalRateLimitException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Phase 10: the client-side throttle and the call counter. */
class ThrottleAdvisorTest {

    private static ChatClient client(ChatModel model, ThrottleAdvisor throttle) {
        when(model.getOptions()).thenReturn(ChatOptions.builder().model("m").build());
        return ChatClient.builder(model).defaultAdvisors(throttle).build();
    }

    @Test
    void failsWithA429WhenThePerMinuteLimitIsUsedUp() {
        var model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ok")))));
        var chat = client(model, new ThrottleAdvisor(2, 2, Duration.ofMillis(200)));

        chat.prompt("1").call().content();
        chat.prompt("2").call().content();

        assertThatThrownBy(() -> chat.prompt("3").call().content())
                .isInstanceOf(LocalRateLimitException.class)
                .hasMessageContaining("per minute");
    }

    @Test
    void neverRunsMoreCallsAtOnceThanAllowed() {
        var running = new AtomicInteger();
        var maxSeen = new AtomicInteger();
        var model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenAnswer(inv -> {
            maxSeen.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(50);
            running.decrementAndGet();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        });
        var chat = client(model, new ThrottleAdvisor(2, 1000, Duration.ofSeconds(5)));

        var counted = ApiCallCounter.count(() -> {
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                var futures = java.util.stream.IntStream.range(0, 6)
                        .mapToObj(i -> CompletableFuture.supplyAsync(ApiCallCounter.inherit(() -> chat.prompt("q").call().content()), executor))
                        .toList();
                futures.forEach(CompletableFuture::join);
            }
            return null;
        });

        assertThat(maxSeen.get()).isLessThanOrEqualTo(2);
        assertThat(counted.calls()).isEqualTo(6);   // counted across threads
    }
}
