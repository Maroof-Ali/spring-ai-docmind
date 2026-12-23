package org.example.docmind.chat;

import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.common.LocalRateLimitException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Client-side throttle, so batch work (agent workflows, evaluations) stays under the free-tier limits.
 *
 * Two simple rules, checked before every model call:
 * 1. At most {@code max-concurrent} calls at the same time (a Semaphore).
 * 2. At most {@code requests-per-minute} calls in any 60 seconds (we remember the start time of recent calls).
 * If a slot is not free within {@code max-wait}, the request fails with HTTP 429.
 *
 * Its order is after the RetryAdvisor, so every retry is also throttled and counted.
 */
@Component
public class ThrottleAdvisor implements CallAdvisor, StreamAdvisor {

    private static final Logger log = LoggerFactory.getLogger(ThrottleAdvisor.class);
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Semaphore concurrent;
    private final int perMinute;
    private final Duration maxWait;
    private final Deque<Instant> recent = new ArrayDeque<>();

    public ThrottleAdvisor(@Value("${docmind.throttle.max-concurrent:2}") int maxConcurrent,
                           @Value("${docmind.throttle.requests-per-minute:15}") int perMinute,
                           @Value("${docmind.throttle.max-wait:60s}") Duration maxWait) {
        this.concurrent = new Semaphore(maxConcurrent, true);
        this.perMinute = perMinute;
        this.maxWait = maxWait;
    }

    @Override
    public String getName() {
        return "DocMindThrottleAdvisor";
    }

    @Override
    public int getOrder() {
        return Integer.MAX_VALUE - 500;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        acquire();
        ApiCallCounter.increment();
        try {
            return chain.nextCall(request);
        } finally {
            concurrent.release();
        }
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> {
                    acquire();
                    ApiCallCounter.increment();
                    return chain.nextStream(request).doFinally(signal -> concurrent.release());
                })
                .subscribeOn(Schedulers.boundedElastic());   // acquire() may block: never on a reactive thread
    }

    /**
     * Throttle a model call that does not go through ChatClient (phase 16: DecisionModel, phase 17: LangChain4j).
     * It does not count the call: the caller does, because one "call" may be several requests (a tool loop).
     */
    public <T> T around(java.util.function.Supplier<T> call) {
        acquire();
        try {
            return call.get();
        } finally {
            concurrent.release();
        }
    }

    private void acquire() {
        Instant deadline = Instant.now().plus(maxWait);
        try {
            if (!concurrent.tryAcquire(maxWait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new LocalRateLimitException("No free slot for a model call within " + maxWait);
            }
            Duration wait;
            while (!(wait = reserveSlot()).isZero()) {
                if (Instant.now().plus(wait).isAfter(deadline)) {
                    concurrent.release();
                    throw new LocalRateLimitException("More than " + perMinute + " model calls per minute");
                }
                log.info("Throttle: {} calls in the last minute, waiting {} ms", perMinute, wait.toMillis());
                Thread.sleep(wait.toMillis());
            }
        } catch (InterruptedException e) {
            concurrent.release();
            Thread.currentThread().interrupt();
            throw new LocalRateLimitException("Interrupted while waiting for a free slot");
        }
    }

    /** Take a place in the per-minute window, or return how long to wait for one. */
    private synchronized Duration reserveSlot() {
        Instant now = Instant.now();
        while (!recent.isEmpty() && recent.peekFirst().isBefore(now.minus(WINDOW))) {
            recent.pollFirst();
        }
        if (recent.size() < perMinute) {
            recent.addLast(now);
            return Duration.ZERO;
        }
        Duration wait = Duration.between(now, recent.peekFirst().plus(WINDOW));
        return wait.isNegative() || wait.isZero() ? Duration.ofMillis(1) : wait;
    }
}
