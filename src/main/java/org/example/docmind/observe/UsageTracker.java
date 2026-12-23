package org.example.docmind.observe;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phase 14: totals since startup, per model, kept in memory (gone after a restart).
 * Also counts requests in the last minute and "today" to compare with the free-tier limits.
 * Google resets the daily limit at midnight Pacific time, so "today" is a Pacific date.
 */
@Component
public class UsageTracker {

    static final ZoneId QUOTA_ZONE = ZoneId.of("America/Los_Angeles");

    /** Counters for one model. Methods are synchronized: simple and fast enough for one laptop. */
    static final class ModelUsage {
        long requests;
        long failedRequests;
        long tokensIn;
        long tokensOut;
        LocalDate day;
        long requestsToday;
        final Deque<Instant> lastMinute = new ArrayDeque<>();
    }

    public record ModelReport(long requests, long failedRequests, long tokensIn, long tokensOut,
                              double paidCostUsd, long requestsLastMinute, Integer freeRequestsPerMinute,
                              long requestsToday, Integer freeRequestsPerDay) {
    }

    private final Map<String, ModelUsage> models = new ConcurrentHashMap<>();
    private final CostCalculator costs;
    private final PricingProperties properties;

    public UsageTracker(CostCalculator costs, PricingProperties properties) {
        this.costs = costs;
        this.properties = properties;
    }

    /** One request was sent to the model (counted before the answer: failed requests use quota too). */
    public void request(String model) {
        var u = models.computeIfAbsent(model, m -> new ModelUsage());
        synchronized (u) {
            Instant now = Instant.now();
            LocalDate today = LocalDate.now(QUOTA_ZONE);
            if (!today.equals(u.day)) {
                u.day = today;
                u.requestsToday = 0;
            }
            u.requests++;
            u.requestsToday++;
            u.lastMinute.addLast(now);
            trim(u, now);
        }
    }

    public void failed(String model) {
        var u = models.computeIfAbsent(model, m -> new ModelUsage());
        synchronized (u) {
            u.failedRequests++;
        }
    }

    public void tokens(String model, long in, long out) {
        var u = models.computeIfAbsent(model, m -> new ModelUsage());
        synchronized (u) {
            u.tokensIn += in;
            u.tokensOut += out;
        }
    }

    public Map<String, ModelReport> report() {
        Map<String, ModelReport> result = new TreeMap<>();
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(QUOTA_ZONE);
        models.forEach((model, u) -> {
            synchronized (u) {
                trim(u, now);
                var limits = properties.freeTier().get(model);
                result.put(model, new ModelReport(u.requests, u.failedRequests, u.tokensIn, u.tokensOut,
                        costs.paidCost(model, u.tokensIn, u.tokensOut), u.lastMinute.size(),
                        limits == null ? null : limits.requestsPerMinute(),
                        today.equals(u.day) ? u.requestsToday : 0,
                        limits == null ? null : limits.requestsPerDay()));
            }
        });
        return result;
    }

    private static void trim(ModelUsage u, Instant now) {
        while (!u.lastMinute.isEmpty() && u.lastMinute.peekFirst().isBefore(now.minusSeconds(60))) {
            u.lastMinute.pollFirst();
        }
    }
}
