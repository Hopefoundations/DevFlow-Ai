package com.devflow.webhook.service;

import com.devflow.activity.ActivityService;
import com.devflow.webhook.domain.WebhookEndpoint;
import com.devflow.webhook.domain.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * Business processing of an accepted webhook event. The MVP handler validates the JSON payload
 * and records a human-readable activity entry (with special summaries for GitHub push and pull
 * request events). Throwing marks the event FAILED so it is retried.
 */
@Component
public class WebhookEventHandler {

    /** Thrown for permanent or transient processing failures; the message is shown to users. */
    public static class ProcessingException extends RuntimeException {
        public ProcessingException(String message) {
            super(message);
        }
    }

    private final ObjectMapper objectMapper;
    private final ActivityService activity;

    public WebhookEventHandler(ObjectMapper objectMapper, ActivityService activity) {
        this.objectMapper = objectMapper;
        this.activity = activity;
    }

    public void handle(WebhookEndpoint endpoint, WebhookEvent event) {
        JsonNode json = null;
        String payload = event.getPayload();
        if (payload != null && !payload.isBlank()) {
            try {
                json = objectMapper.readTree(payload);
            } catch (Exception e) {
                throw new ProcessingException("Payload is not valid JSON");
            }
        }
        String summary = summarize(endpoint, event, json);
        activity.record(event.getWorkspaceId(), null, null, "webhook.processed", "WEBHOOK_EVENT", event.getId(), summary);
    }

    private String summarize(WebhookEndpoint endpoint, WebhookEvent event, JsonNode json) {
        String type = event.getEventType() == null ? "event" : event.getEventType();
        String prefix = "Webhook \"" + endpoint.getName() + "\": ";
        if (json != null && "push".equals(type)) {
            String repo = json.path("repository").path("full_name").asText("unknown repo");
            int commits = json.path("commits").size();
            return prefix + "push to " + repo + " (" + commits + " commit" + (commits == 1 ? "" : "s") + ")";
        }
        if (json != null && "pull_request".equals(type)) {
            return prefix + "pull request #" + json.path("number").asText("?") + " "
                    + json.path("action").asText("updated") + " in "
                    + json.path("repository").path("full_name").asText("unknown repo");
        }
        return prefix + "received " + type;
    }
}
