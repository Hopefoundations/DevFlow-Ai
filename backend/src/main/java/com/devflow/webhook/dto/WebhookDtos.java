package com.devflow.webhook.dto;

import com.devflow.common.web.KeyValue;
import com.devflow.webhook.domain.WebhookEndpoint.SignatureScheme;
import com.devflow.webhook.domain.WebhookEvent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WebhookDtos {

    private WebhookDtos() {
    }

    public record CreateEndpointRequest(@NotBlank @Size(max = 120) String name, @Size(max = 1000) String description,
                                        SignatureScheme signatureScheme) {
    }

    public record UpdateEndpointRequest(@Size(min = 1, max = 120) String name, @Size(max = 1000) String description,
                                        Boolean enabled) {
    }

    public record EndpointDto(UUID id, String name, String description, String direction, String receiveUrl,
                              SignatureScheme signatureScheme, boolean enabled, Instant lastReceivedAt,
                              Map<String, Long> eventCounts, Instant createdAt) {
    }

    /** Returned only on create / rotate: the plaintext secret is shown exactly once. */
    public record EndpointWithSecretDto(EndpointDto endpoint, String secret) {
    }

    public record EventSummaryDto(UUID id, UUID endpointId, String endpointName, String eventType,
                                  WebhookEvent.Status status, boolean signatureValid, int attempts, int duplicateCount,
                                  String lastError, int payloadSize, Instant receivedAt, Instant processedAt,
                                  Instant nextRetryAt) {
    }

    public record EventDetailDto(UUID id, UUID endpointId, String endpointName, String idempotencyKey,
                                 String eventType, WebhookEvent.Status status, boolean signatureValid, int attempts,
                                 int duplicateCount, String lastError, List<KeyValue> headers, String payload,
                                 int payloadSize, String sourceIp, Instant receivedAt, Instant processedAt,
                                 Instant nextRetryAt) {
    }
}
