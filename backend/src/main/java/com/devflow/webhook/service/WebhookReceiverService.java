package com.devflow.webhook.service;

import com.devflow.common.crypto.EncryptionService;
import com.devflow.common.crypto.Tokens;
import com.devflow.common.web.KeyValue;
import com.devflow.config.DevFlowProperties;
import com.devflow.webhook.domain.WebhookEndpoint;
import com.devflow.webhook.domain.WebhookEvent;
import com.devflow.webhook.repository.WebhookEndpointRepository;
import com.devflow.webhook.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Public webhook intake pipeline:
 * <ol>
 *   <li>find enabled endpoint by its unguessable public id</li>
 *   <li>verify the HMAC signature (rejected deliveries are logged without their payload)</li>
 *   <li>de-duplicate with the idempotency key (unique index makes this race-safe)</li>
 *   <li>store the event, then process it</li>
 * </ol>
 */
@Service
public class WebhookReceiverService {

    private static final Logger log = LoggerFactory.getLogger(WebhookReceiverService.class);

    private static final List<String> IDEMPOTENCY_HEADERS = List.of(
            "idempotency-key", "x-idempotency-key", "x-devflow-event-id", "x-github-delivery", "x-request-id");
    private static final List<String> EVENT_TYPE_HEADERS = List.of("x-github-event", "x-devflow-event", "x-event-type");
    private static final Set<String> STORED_HEADERS = Set.of(
            "content-type", "user-agent", "x-github-event", "x-github-delivery", "x-github-hook-id", "x-devflow-event",
            "x-devflow-event-id", "x-devflow-timestamp", "idempotency-key", "x-idempotency-key", "x-request-id",
            "x-event-type");

    public enum Outcome { ACCEPTED, DUPLICATE, REJECTED, NOT_FOUND }

    public record ReceiveResult(Outcome outcome, WebhookEvent.Status status, java.util.UUID eventId, String message) {
    }

    private final WebhookEndpointRepository endpoints;
    private final WebhookEventRepository events;
    private final EncryptionService encryption;
    private final WebhookProcessor processor;
    private final ObjectMapper objectMapper;
    private final DevFlowProperties.Webhooks cfg;

    public WebhookReceiverService(WebhookEndpointRepository endpoints, WebhookEventRepository events,
                                  EncryptionService encryption, WebhookProcessor processor, ObjectMapper objectMapper,
                                  DevFlowProperties properties) {
        this.endpoints = endpoints;
        this.events = events;
        this.encryption = encryption;
        this.processor = processor;
        this.objectMapper = objectMapper;
        this.cfg = properties.webhooks();
    }

    /** @param headers lower-cased header names */
    public ReceiveResult receive(String publicId, Map<String, String> headers, byte[] body, String sourceIp) {
        Optional<WebhookEndpoint> found = endpoints.findByPublicId(publicId).filter(WebhookEndpoint::isEnabled);
        if (found.isEmpty()) {
            return new ReceiveResult(Outcome.NOT_FOUND, null, null, "Unknown or disabled webhook endpoint");
        }
        WebhookEndpoint ep = found.get();
        Instant now = Instant.now();
        markReceived(ep, now);

        String secret = encryption.decrypt(ep.getEncryptedSecret());
        WebhookSignatureVerifier.Result verification = WebhookSignatureVerifier.verify(
                ep.getSignatureScheme(), secret, headers, body, now, cfg.signatureTolerance());
        if (!verification.valid()) {
            WebhookEvent rejected = baseEvent(ep, headers, body, sourceIp, now);
            rejected.setStatus(WebhookEvent.Status.REJECTED);
            rejected.setSignatureValid(false);
            rejected.setLastError(verification.reason());
            rejected.setPayload(null); // never store unauthenticated payloads
            events.save(rejected);
            log.info("Rejected webhook delivery on endpoint {}: {}", ep.getId(), verification.reason());
            return new ReceiveResult(Outcome.REJECTED, WebhookEvent.Status.REJECTED, rejected.getId(), verification.reason());
        }

        String key = idempotencyKey(headers, body);
        Optional<WebhookEvent> existing = events.findByEndpointIdAndIdempotencyKey(ep.getId(), key);
        if (existing.isPresent()) {
            return duplicate(existing.get());
        }

        WebhookEvent event = baseEvent(ep, headers, body, sourceIp, now);
        event.setIdempotencyKey(key);
        event.setStatus(WebhookEvent.Status.RECEIVED);
        event.setSignatureValid(true);
        event.setPayload(new String(body, StandardCharsets.UTF_8));
        event.setEventType(eventType(headers, body));
        try {
            events.saveAndFlush(event);
        } catch (DataIntegrityViolationException race) {
            // Another request with the same key won the race: treat this one as a duplicate.
            return events.findByEndpointIdAndIdempotencyKey(ep.getId(), key).map(this::duplicate)
                    .orElseThrow(() -> race);
        }
        WebhookEvent.Status status = processor.process(event.getId());
        return new ReceiveResult(Outcome.ACCEPTED, status, event.getId(), null);
    }

    private ReceiveResult duplicate(WebhookEvent original) {
        events.incrementDuplicate(original.getId(), Instant.now());
        return new ReceiveResult(Outcome.DUPLICATE, original.getStatus(), original.getId(),
                "Duplicate delivery ignored (idempotency key already processed)");
    }

    private void markReceived(WebhookEndpoint ep, Instant now) {
        endpoints.touchLastReceived(ep.getId(), now);
    }

    private WebhookEvent baseEvent(WebhookEndpoint ep, Map<String, String> headers, byte[] body, String ip, Instant now) {
        WebhookEvent e = new WebhookEvent();
        e.setEndpointId(ep.getId());
        e.setWorkspaceId(ep.getWorkspaceId());
        e.setReceivedAt(now);
        e.setPayloadSize(body.length);
        e.setSourceIp(ip == null ? null : (ip.length() > 64 ? ip.substring(0, 64) : ip));
        List<KeyValue> stored = new ArrayList<>();
        headers.forEach((k, v) -> {
            if (STORED_HEADERS.contains(k)) {
                stored.add(new KeyValue(k, v.length() > 500 ? v.substring(0, 500) : v, true));
            }
        });
        e.setHeaders(stored);
        return e;
    }

    /** Provider delivery id when present; otherwise a SHA-256 of the body (identical payloads are treated as duplicates). */
    static String idempotencyKey(Map<String, String> headers, byte[] body) {
        for (String h : IDEMPOTENCY_HEADERS) {
            String v = headers.get(h);
            if (v != null && !v.isBlank()) {
                String trimmed = v.trim();
                return "hdr:" + (trimmed.length() > 200 ? Tokens.sha256Hex(trimmed) : trimmed);
            }
        }
        return "sha256:" + Tokens.sha256Hex(body);
    }

    private String eventType(Map<String, String> headers, byte[] body) {
        for (String h : EVENT_TYPE_HEADERS) {
            String v = headers.get(h);
            if (v != null && !v.isBlank()) {
                return truncate(v.trim());
            }
        }
        try {
            JsonNode json = objectMapper.readTree(body);
            for (String field : List.of("type", "event", "event_type")) {
                if (json != null && json.path(field).isTextual()) {
                    return truncate(json.path(field).asText());
                }
            }
        } catch (Exception ignored) {
            // not JSON: the processor will report it
        }
        return null;
    }

    private static String truncate(String s) {
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    /** Lower-cases header names for case-insensitive lookups. */
    public static Map<String, String> normalize(Map<String, String> raw) {
        Map<String, String> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> out.put(k.toLowerCase(java.util.Locale.ROOT), v));
        return out;
    }
}
