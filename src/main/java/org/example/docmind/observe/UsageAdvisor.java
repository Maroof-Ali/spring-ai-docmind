package org.example.docmind.observe;

import org.example.docmind.common.ApiCallCounter;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Phase 14: records every real model call (retries included): one request for the quota counters,
 * then the tokens from the response metadata. Runs right before the model (after retry and throttle).
 */
@Component
public class UsageAdvisor implements CallAdvisor, StreamAdvisor {

    private final UsageTracker tracker;
    private final CostCalculator costs;

    public UsageAdvisor(UsageTracker tracker, CostCalculator costs) {
        this.tracker = tracker;
        this.costs = costs;
    }

    @Override
    public String getName() {
        return "DocMindUsageAdvisor";
    }

    @Override
    public int getOrder() {
        return Integer.MAX_VALUE - 400;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String model = modelOf(request);
        tracker.request(model);
        try {
            var response = chain.nextCall(request);
            record(model, response.chatResponse());
            return response;
        } catch (RuntimeException e) {
            tracker.failed(model);
            throw e;
        }
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        String model = modelOf(request);
        var last = new AtomicReference<ChatResponse>();
        return Flux.defer(() -> {
                    tracker.request(model);
                    return chain.nextStream(request);
                })
                // Gemini sends the token counts with the stream's chunks; the last one has the totals.
                .doOnNext(r -> {
                    if (r.chatResponse() != null && r.chatResponse().getMetadata().getUsage().getTotalTokens() > 0) {
                        last.set(r.chatResponse());
                    }
                })
                .doOnError(e -> tracker.failed(model))
                .doOnComplete(() -> record(model, last.get()));
    }

    private void record(String model, ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return;
        }
        Usage usage = response.getMetadata().getUsage();
        long in = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        long out = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        tracker.tokens(model, in, out);
        ApiCallCounter.addUsage(in, out, costs.paidCost(model, in, out));
    }

    private static String modelOf(ChatClientRequest request) {
        var options = request.prompt().getOptions();
        return options != null && options.getModel() != null ? options.getModel() : "unknown";
    }
}
