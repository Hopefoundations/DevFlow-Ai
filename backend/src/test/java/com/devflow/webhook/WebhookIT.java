package com.devflow.webhook;

import com.devflow.support.IntegrationTestBase;
import com.devflow.webhook.service.WebhookSignatureVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebhookIT extends IntegrationTestBase {

    private MockHttpServletRequestBuilder delivery(String publicId, String secret, byte[] body, long ts) {
        return post("/api/hooks/" + publicId).with(randomIp())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-DevFlow-Timestamp", Long.toString(ts))
                .header("X-DevFlow-Signature", "v1=" + WebhookSignatureVerifier.devflowSignature(secret, ts, body))
                .header("X-DevFlow-Event", "order.created")
                .content(body);
    }

    @Test
    void verifiesSignaturesStoresEventsAndIsIdempotent() throws Exception {
        Session s = register("Hooks");
        String ws = "/api/workspaces/" + s.workspaceId();
        JsonNode created = body(mvc.perform(authJson(post(ws + "/webhooks"), s, Map.of("name", "Orders")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.secret").value(org.hamcrest.Matchers.startsWith("whsec_")))
                .andReturn());
        String secret = created.get("secret").asText();
        String receiveUrl = created.at("/endpoint/receiveUrl").asText();
        String publicId = receiveUrl.substring(receiveUrl.lastIndexOf('/') + 1);
        long now = Instant.now().getEpochSecond();
        byte[] payload = "{\"id\":\"ord_1\",\"total\":42}".getBytes(StandardCharsets.UTF_8);

        mvc.perform(delivery(publicId, secret, payload, now))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        // Same delivery again: acknowledged but not processed twice.
        mvc.perform(delivery(publicId, secret, payload, now))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("duplicate"));

        // Wrong secret, stale timestamp, unknown endpoint.
        mvc.perform(delivery(publicId, "whsec_wrong", "{\"id\":2}".getBytes(StandardCharsets.UTF_8), now))
                .andExpect(status().isUnauthorized());
        mvc.perform(delivery(publicId, secret, "{\"id\":3}".getBytes(StandardCharsets.UTF_8), now - 3600))
                .andExpect(status().isUnauthorized());
        mvc.perform(delivery("does-not-exist", secret, payload, now)).andExpect(status().isNotFound());

        // Invalid JSON with a valid signature: stored as FAILED with a retry scheduled.
        mvc.perform(delivery(publicId, secret, "not json".getBytes(StandardCharsets.UTF_8), now))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("FAILED"));

        JsonNode events = body(mvc.perform(auth(get(ws + "/webhook-events?size=50"), s))
                .andExpect(status().isOk()).andReturn()).get("items");
        int processed = 0, rejected = 0, failed = 0;
        for (JsonNode e : events) {
            switch (e.get("status").asText()) {
                case "PROCESSED" -> {
                    processed++;
                    org.assertj.core.api.Assertions.assertThat(e.get("duplicateCount").asInt()).isEqualTo(1);
                }
                case "REJECTED" -> rejected++;
                case "FAILED" -> failed++;
                default -> { }
            }
        }
        org.assertj.core.api.Assertions.assertThat(processed).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(rejected).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(failed).isEqualTo(1);

        // The webhook management API never echoes the secret again.
        mvc.perform(auth(get(ws + "/webhooks"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].secret").doesNotExist());
    }
}
