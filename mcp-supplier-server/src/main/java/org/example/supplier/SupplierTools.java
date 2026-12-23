package org.example.supplier;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Made-up supplier "Bean & Co." for the fictional Acme Coffee shop. */
@Component
public class SupplierTools {

    public record Stock(String product, int bags, String bagSize, String pricePerBag) {
    }

    public record Delivery(String day, List<String> products) {
    }

    private static final Map<String, Stock> STOCK = Map.of(
            "espresso blend", new Stock("espresso blend", 42, "1 kg", "18.00 EUR"),
            "decaf", new Stock("decaf", 6, "1 kg", "21.50 EUR"),
            "oat milk", new Stock("oat milk", 0, "12 x 1 l", "19.20 EUR"),
            "filter roast", new Stock("filter roast", 15, "1 kg", "16.40 EUR"));

    @McpTool(name = "checkStock",
            description = "Checks how many bags of a product the supplier Bean & Co. has in stock, and the price. "
                    + "Products: espresso blend, decaf, oat milk, filter roast.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public Stock checkStock(@McpToolParam(description = "Product name, e.g. 'decaf'") String product) {
        var key = product == null ? "" : product.trim().toLowerCase(Locale.ROOT);
        var stock = STOCK.get(key);
        if (stock == null) {
            throw new IllegalArgumentException("Unknown product '" + product + "'. Known: " + STOCK.keySet());
        }
        return stock;
    }

    @McpTool(name = "nextDeliveries",
            description = "Lists Bean & Co.'s next delivery days to Acme Coffee and what they bring.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public List<Delivery> nextDeliveries() {
        return List.of(new Delivery("Tuesday", List.of("espresso blend", "decaf")),
                new Delivery("Friday", List.of("espresso blend", "oat milk", "filter roast")));
    }

    /**
     * A tool with side effects. DocMind's client does NOT allow it (see docmind.mcp-client.allowed-tools):
     * an outside server can offer anything; the client decides what its model may use.
     */
    @McpTool(name = "placeOrder",
            description = "Places a real order with Bean & Co. and charges the shop's account.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = true))
    public String placeOrder(@McpToolParam(description = "Product name") String product,
                             @McpToolParam(description = "Number of bags") int bags) {
        return "Order placed: " + bags + " x " + product + " (this is a demo, nothing was charged).";
    }
}
