package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Metrics cover every tenant, so only the operator's scraper may read them. */
@SpringBootTest
@AutoConfigureMockMvc
class MetricsEndpointIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theScraperWithItsTokenSeesTheOperationalMetrics() throws Exception {
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer test-scrape-token"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("nexxauth_payments_pending")))
                .andExpect(content().string(containsString("nexxauth_webhooks_queued")))
                .andExpect(content().string(containsString("nexxauth_notifications_sends_limit")));
    }

    @Test
    void anyoneElseIsTurnedAway() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().is4xxClientError());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer wrong"))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Basic dGVzdC1zY3JhcGUtdG9rZW4="))
                .andExpect(status().is4xxClientError());
    }
}
