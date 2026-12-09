package com.devflow.webhook.service;

import com.devflow.activity.ActivityService;
import com.devflow.common.crypto.EncryptionService;
import com.devflow.common.crypto.Tokens;
import com.devflow.common.error.ApiException;
import com.devflow.common.web.PageResponse;
import com.devflow.config.DevFlowProperties;
import com.devflow.webhook.domain.WebhookEndpoint;
import com.devflow.webhook.domain.WebhookEvent;
import com.devflow.webhook.dto.WebhookDtos.CreateEndpointRequest;
import com.devflow.webhook.dto.WebhookDtos.EndpointDto;
import com.devflow.webhook.dto.WebhookDtos.EndpointWithSecretDto;
import com.devflow.webhook.dto.WebhookDtos.EventDetailDto;
import com.devflow.webhook.dto.WebhookDtos.EventSummaryDto;
import com.devflow.webhook.dto.WebhookDtos.UpdateEndpointRequest;
import com.devflow.webhook.repository.WebhookEndpointRepository;
import com.devflow.webhook.repository.WebhookEventRepository;
import com.devflow.webhook.service.WebhookReceiverService.ReceiveResult;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Management API for webhook endpoints and their event history. */
@Service
public class WebhookService {

    private final WebhookEndpointRepository endpoints;
    private final WebhookEventRepository events;
    private final WorkspaceAccessService access;
    private final EncryptionService encryption;
    private final WebhookProcessor processor;
    private final WebhookReceiverService receiver;
    private final ActivityService activity;
    private final String publicBaseUrl;

    public WebhookService(WebhookEndpointRepository endpoints, WebhookEventRepository events,
                          WorkspaceAccessService access, EncryptionService encryption, WebhookProcessor processor,
                          WebhookReceiverService receiver, ActivityService activity, DevFlowProperties properties) {
        this.endpoints = endpoints;
        this.events = events;
        this.access = access;
        this.encryption = encryption;
        this.processor = processor;
        this.receiver = receiver;
        this.activity = activity;
        this.publicBaseUrl = properties.publicBaseUrl().replaceAll("/+$", "");
    }

    // ------------------------------------------------------------------ endpoints

    @Transactional(readOnly = true)
    public List<EndpointDto> list(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Map<UUID, Map<String, Long>> counts = new HashMap<>();
        for (Object[] r : events.countByEndpointAndStatus(workspaceId)) {
            counts.computeIfAbsent((UUID) r[0], k -> new LinkedHashMap<>()).put(r[1].toString(), (Long) r[2]);
        }
        return endpoints.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .map(e -> toDto(e, counts.getOrDefault(e.getId(), Map.of()))).toList();
    }

    @Transactional
    public EndpointWithSecretDto create(UUID workspaceId, UUID userId, CreateEndpointRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        String name = request.name().trim();
        if (endpoints.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
            throw ApiException.conflict("A webhook endpoint with this name already exists");
        }
        String secret = newSecret();
        WebhookEndpoint e = new WebhookEndpoint();
        e.setWorkspaceId(workspaceId);
        e.setName(name);
        e.setDescription(request.description());
        e.setSignatureScheme(request.signatureScheme() == null
                ? WebhookEndpoint.SignatureScheme.DEVFLOW_HMAC_SHA256 : request.signatureScheme());
        e.setPublicId(Tokens.randomUrlSafe(24));
        e.setEncryptedSecret(encryption.encrypt(secret));
        e.setCreatedBy(userId);
        endpoints.save(e);
        activity.record(workspaceId, null, userId, "webhook.created", "WEBHOOK_ENDPOINT", e.getId(),
                "Created webhook endpoint \"" + e.getName() + "\"");
        return new EndpointWithSecretDto(toDto(e, Map.of()), secret);
    }

    @Transactional
    public EndpointDto update(UUID workspaceId, UUID endpointId, UUID userId, UpdateEndpointRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        WebhookEndpoint e = load(workspaceId, endpointId);
        if (request.name() != null && !request.name().isBlank() && !request.name().trim().equalsIgnoreCase(e.getName())) {
            if (endpoints.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, request.name().trim())) {
                throw ApiException.conflict("A webhook endpoint with this name already exists");
            }
            e.setName(request.name().trim());
        }
        if (request.description() != null) {
            e.setDescription(request.description());
        }
        if (request.enabled() != null) {
            e.setEnabled(request.enabled());
        }
        return toDto(e, Map.of());
    }

    @Transactional
    public EndpointWithSecretDto rotateSecret(UUID workspaceId, UUID endpointId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        WebhookEndpoint e = load(workspaceId, endpointId);
        String secret = newSecret();
        e.setEncryptedSecret(encryption.encrypt(secret));
        activity.record(workspaceId, null, userId, "webhook.secret_rotated", "WEBHOOK_ENDPOINT", e.getId(),
                "Rotated signing secret of webhook \"" + e.getName() + "\"");
        return new EndpointWithSecretDto(toDto(e, Map.of()), secret);
    }

    @Transactional
    public void delete(UUID workspaceId, UUID endpointId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        WebhookEndpoint e = load(workspaceId, endpointId);
        endpoints.delete(e);
        activity.record(workspaceId, null, userId, "webhook.deleted", "WEBHOOK_ENDPOINT", endpointId,
                "Deleted webhook endpoint \"" + e.getName() + "\"");
    }

    /**
     * Sends a correctly signed test event through the real intake pipeline (signature check,
     * idempotency, processing) so users can verify an endpoint without external tools.
     */
    public EventDetailDto sendTestEvent(UUID workspaceId, UUID endpointId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        WebhookEndpoint e = load(workspaceId, endpointId);
        if (!e.isEnabled()) {
            throw ApiException.conflict("Enable the endpoint before sending a test event");
        }
        String eventId = "evt_test_" + Tokens.randomUrlSafe(9);
        long ts = Instant.now().getEpochSecond();
        byte[] body = ("{\"type\":\"devflow.test\",\"id\":\"" + eventId + "\",\"sentAt\":" + ts
                + ",\"data\":{\"message\":\"Hello from DevFlow\"}}").getBytes(StandardCharsets.UTF_8);
        String secret = encryption.decrypt(e.getEncryptedSecret());
        Map<String, String> headers = new HashMap<>();
        headers.put("content-type", "application/json");
        headers.put("user-agent", "DevFlow-Test-Sender");
        headers.put("x-devflow-event-id", eventId);
        if (e.getSignatureScheme() == WebhookEndpoint.SignatureScheme.DEVFLOW_HMAC_SHA256) {
            headers.put(WebhookSignatureVerifier.HEADER_TIMESTAMP, Long.toString(ts));
            headers.put(WebhookSignatureVerifier.HEADER_SIGNATURE, "v1=" + WebhookSignatureVerifier.devflowSignature(secret, ts, body));
        } else {
            headers.put(WebhookSignatureVerifier.HEADER_GITHUB_SIGNATURE, "sha256=" + Tokens.hmacSha256Hex(secret, body));
            headers.put("x-github-event", "ping");
        }
        ReceiveResult result = receiver.receive(e.getPublicId(), headers, body, "internal-test");
        return getEvent(workspaceId, result.eventId(), userId);
    }

    // ------------------------------------------------------------------ events

    @Transactional(readOnly = true)
    public PageResponse<EventSummaryDto> listEvents(UUID workspaceId, UUID userId, UUID endpointId,
                                                    WebhookEvent.Status status, int page, int size) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Specification<WebhookEvent> spec = (r, q, cb) -> cb.equal(r.get("workspaceId"), workspaceId);
        if (endpointId != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("endpointId"), endpointId));
        }
        if (status != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
        }
        var result = events.findAll(spec, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100),
                Sort.by(Sort.Direction.DESC, "receivedAt")));
        Map<UUID, String> names = endpointNames(workspaceId);
        return PageResponse.of(result, ev -> toSummary(ev, names));
    }

    @Transactional(readOnly = true)
    public EventDetailDto getEvent(UUID workspaceId, UUID eventId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        WebhookEvent e = events.findByIdAndWorkspaceId(eventId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Webhook event"));
        String name = endpoints.findById(e.getEndpointId()).map(WebhookEndpoint::getName).orElse(null);
        return new EventDetailDto(e.getId(), e.getEndpointId(), name, e.getIdempotencyKey(), e.getEventType(),
                e.getStatus(), e.isSignatureValid(), e.getAttempts(), e.getDuplicateCount(), e.getLastError(),
                e.getHeaders(), e.getPayload(), e.getPayloadSize(), e.getSourceIp(), e.getReceivedAt(),
                e.getProcessedAt(), e.getNextRetryAt());
    }

    /** Manually re-runs processing of a FAILED event (allowed even after automatic retries are exhausted). */
    public EventDetailDto retry(UUID workspaceId, UUID eventId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        WebhookEvent e = events.findByIdAndWorkspaceId(eventId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Webhook event"));
        if (e.getStatus() != WebhookEvent.Status.FAILED) {
            throw ApiException.conflict("Only FAILED events can be retried (current status: " + e.getStatus() + ")");
        }
        processor.process(eventId);
        return getEvent(workspaceId, eventId, userId);
    }

    @Transactional(readOnly = true)
    public List<EventSummaryDto> recentEvents(UUID workspaceId, int limit) {
        Map<UUID, String> names = endpointNames(workspaceId);
        return events.findByWorkspaceIdOrderByReceivedAtDesc(workspaceId, PageRequest.of(0, limit)).stream()
                .map(e -> toSummary(e, names)).toList();
    }

    // ------------------------------------------------------------------ helpers

    private Map<UUID, String> endpointNames(UUID workspaceId) {
        return endpoints.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .collect(Collectors.toMap(WebhookEndpoint::getId, WebhookEndpoint::getName, (a, b) -> a));
    }

    private static String newSecret() {
        return "whsec_" + Tokens.randomUrlSafe(32);
    }

    private WebhookEndpoint load(UUID workspaceId, UUID endpointId) {
        return endpoints.findByIdAndWorkspaceId(endpointId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Webhook endpoint"));
    }

    private EndpointDto toDto(WebhookEndpoint e, Map<String, Long> counts) {
        return new EndpointDto(e.getId(), e.getName(), e.getDescription(), e.getDirection(),
                publicBaseUrl + "/api/hooks/" + e.getPublicId(), e.getSignatureScheme(), e.isEnabled(),
                e.getLastReceivedAt(), counts, e.getCreatedAt());
    }

    private static EventSummaryDto toSummary(WebhookEvent e, Map<UUID, String> names) {
        return new EventSummaryDto(e.getId(), e.getEndpointId(), names.get(e.getEndpointId()), e.getEventType(),
                e.getStatus(), e.isSignatureValid(), e.getAttempts(), e.getDuplicateCount(), e.getLastError(),
                e.getPayloadSize(), e.getReceivedAt(), e.getProcessedAt(), e.getNextRetryAt());
    }
}
