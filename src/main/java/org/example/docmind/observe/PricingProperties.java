package org.example.docmind.observe;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * Phase 14: prices and free-tier limits from application.yaml (docmind.pricing / docmind.free-tier).
 *
 * @param pricing  USD per 1 million tokens on the PAID tier, per model name
 * @param freeTier free-tier limits per model name (check yours at aistudio.google.com/rate-limit)
 */
@ConfigurationProperties(prefix = "docmind")
public record PricingProperties(Map<String, Price> pricing, Map<String, Limits> freeTier) {

    public record Price(double inputPerMillion, double outputPerMillion) {
    }

    public record Limits(int requestsPerMinute, int requestsPerDay) {
    }

    public PricingProperties {
        pricing = pricing == null ? Map.of() : pricing;
        freeTier = freeTier == null ? Map.of() : freeTier;
    }
}
