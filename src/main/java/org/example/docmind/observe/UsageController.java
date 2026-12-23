package org.example.docmind.observe;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/** Phase 14: GET /api/usage: tokens, cost and free-tier quota use since the app started. */
@RestController
public class UsageController {

    public record Usage(Instant since, long requests, long tokensIn, long tokensOut,
                        double actualCostUsd, double paidTierCostUsd, double claudeHaikuCostUsd,
                        LocalDate quotaDay, Map<String, UsageTracker.ModelReport> models) {
    }

    /** For comparison: the same tokens on Claude Haiku 5.5 (see docmind.pricing). */
    static final String COMPARISON_MODEL = "claude-haiku-5-5";

    private final UsageTracker tracker;
    private final CostCalculator costs;
    private final Instant since = Instant.now();

    public UsageController(UsageTracker tracker, CostCalculator costs) {
        this.tracker = tracker;
        this.costs = costs;
    }

    @GetMapping("/api/usage")
    public Usage usage() {
        var models = tracker.report();
        long requests = models.values().stream().mapToLong(UsageTracker.ModelReport::requests).sum();
        long in = models.values().stream().mapToLong(UsageTracker.ModelReport::tokensIn).sum();
        long out = models.values().stream().mapToLong(UsageTracker.ModelReport::tokensOut).sum();
        double paid = models.values().stream().mapToDouble(UsageTracker.ModelReport::paidCostUsd).sum();
        return new Usage(since, requests, in, out, 0.0, round(paid),
                round(costs.paidCost(COMPARISON_MODEL, in, out)), LocalDate.now(UsageTracker.QUOTA_ZONE), models);
    }

    private static double round(double usd) {
        return Math.round(usd * 1_000_000) / 1_000_000.0;
    }
}
