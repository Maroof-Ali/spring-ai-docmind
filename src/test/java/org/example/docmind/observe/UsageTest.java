package org.example.docmind.observe;

import org.example.docmind.chat.ChatController;
import org.example.docmind.chat.ChatTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 14: usage headers and GET /api/usage, with a fake model that reports 1000 input and 200 output tokens. */
@WebMvcTest({ChatController.class, UsageController.class})
@Import({ChatTestConfig.class, UsageFilter.class, UsageHeadersAdvice.class})
class UsageTest {

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        var options = ChatOptions.builder().model("gemini-3.5-flash-lite").build();
        when(chatModel.getOptions()).thenReturn(options);
        when(chatModel.getDefaultOptions()).thenReturn(options);
        var metadata = ChatResponseMetadata.builder().usage(new DefaultUsage(1000, 200)).build();
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))), metadata));
    }

    @Test
    void aiResponsesCarryTokenAndCostHeaders() throws Exception {
        // paid tier lite: 1000 x 0.30 / 1M + 200 x 2.50 / 1M = 0.0003 + 0.0005 = 0.0008 USD
        mvc.perform(get("/api/chat").param("message", "hi"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Model-Calls", "1"))
                .andExpect(header().string("X-Tokens-In", "1000"))
                .andExpect(header().string("X-Tokens-Out", "200"))
                .andExpect(header().string("X-Cost-USD", "0.000800"))
                .andExpect(header().string("X-Cost-Actual-USD", "0"))
                .andExpect(header().exists("X-Duration-Ms"));
    }

    @Test
    void usageEndpointShowsTotalsAndQuota() throws Exception {
        mvc.perform(get("/api/chat").param("message", "one"));
        mvc.perform(get("/api/chat").param("message", "two"));

        mvc.perform(get("/api/usage"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Tokens-In"))       // no model call in this request
                .andExpect(jsonPath("$.actualCostUsd").value(0.0))
                .andExpect(jsonPath("$.models['gemini-3.5-flash-lite'].requestsToday").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.models['gemini-3.5-flash-lite'].freeRequestsPerDay").value(1000));
    }

    @Test
    void costCalculatorUsesThePriceTable() {
        var prices = new PricingProperties(Map.of(
                "gemini-3.8-flash", new PricingProperties.Price(0.75, 3.75)), Map.of());
        var costs = new CostCalculator(prices);

        assertThat(costs.paidCost("gemini-3.8-flash", 1_000_000, 1_000_000)).isEqualTo(4.50);
        assertThat(costs.paidCost("some-unknown-model", 1000, 1000)).isZero();
    }
}
