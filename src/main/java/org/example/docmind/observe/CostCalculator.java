package org.example.docmind.observe;

import org.springframework.stereotype.Component;

/**
 * Turns tokens into money with the price table. On the free tier the real cost is always $0;
 * this shows what the same tokens would cost on the paid tier.
 */
@Component
public class CostCalculator {

    private final PricingProperties properties;

    public CostCalculator(PricingProperties properties) {
        this.properties = properties;
    }

    /** Paid-tier cost in USD, or 0 if the model is not in the price table. */
    public double paidCost(String model, long tokensIn, long tokensOut) {
        var price = model == null ? null : properties.pricing().get(model);
        if (price == null) {
            return 0.0;
        }
        return tokensIn * price.inputPerMillion() / 1_000_000 + tokensOut * price.outputPerMillion() / 1_000_000;
    }

    public boolean knows(String model) {
        return model != null && properties.pricing().containsKey(model);
    }
}
