package com.devflow.webhook.web;

import com.devflow.common.security.CurrentUser;
import com.devflow.common.web.PageResponse;
import com.devflow.webhook.domain.WebhookEvent;
import com.devflow.webhook.dto.WebhookDtos.CreateEndpointRequest;
import com.devflow.webhook.dto.WebhookDtos.EndpointDto;
import com.devflow.webhook.dto.WebhookDtos.EndpointWithSecretDto;
import com.devflow.webhook.dto.WebhookDtos.EventDetailDto;
import com.devflow.webhook.dto.WebhookDtos.EventSummaryDto;
import com.devflow.webhook.dto.WebhookDtos.UpdateEndpointRequest;
import com.devflow.webhook.service.WebhookService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Authenticated management API for webhook endpoints and delivery history. */
@RestController
@RequestMapping("/api/workspaces/{workspaceId}")
public class WebhookController {

    private final WebhookService service;

    public WebhookController(WebhookService service) {
        this.service = service;
    }

    @GetMapping("/webhooks")
    public List<EndpointDto> list(@PathVariable UUID workspaceId) {
        return service.list(workspaceId, CurrentUser.id());
    }

    @PostMapping("/webhooks")
    @ResponseStatus(HttpStatus.CREATED)
    public EndpointWithSecretDto create(@PathVariable UUID workspaceId, @Valid @RequestBody CreateEndpointRequest request) {
        return service.create(workspaceId, CurrentUser.id(), request);
    }

    @PatchMapping("/webhooks/{endpointId}")
    public EndpointDto update(@PathVariable UUID workspaceId, @PathVariable UUID endpointId,
                              @Valid @RequestBody UpdateEndpointRequest request) {
        return service.update(workspaceId, endpointId, CurrentUser.id(), request);
    }

    @PostMapping("/webhooks/{endpointId}/rotate-secret")
    public EndpointWithSecretDto rotate(@PathVariable UUID workspaceId, @PathVariable UUID endpointId) {
        return service.rotateSecret(workspaceId, endpointId, CurrentUser.id());
    }

    @PostMapping("/webhooks/{endpointId}/test")
    public EventDetailDto test(@PathVariable UUID workspaceId, @PathVariable UUID endpointId) {
        return service.sendTestEvent(workspaceId, endpointId, CurrentUser.id());
    }

    @DeleteMapping("/webhooks/{endpointId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId, @PathVariable UUID endpointId) {
        service.delete(workspaceId, endpointId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/webhook-events")
    public PageResponse<EventSummaryDto> events(@PathVariable UUID workspaceId,
                                                @RequestParam(required = false) UUID endpointId,
                                                @RequestParam(required = false) WebhookEvent.Status status,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "25") int size) {
        return service.listEvents(workspaceId, CurrentUser.id(), endpointId, status, page, size);
    }

    @GetMapping("/webhook-events/{eventId}")
    public EventDetailDto event(@PathVariable UUID workspaceId, @PathVariable UUID eventId) {
        return service.getEvent(workspaceId, eventId, CurrentUser.id());
    }

    @PostMapping("/webhook-events/{eventId}/retry")
    public EventDetailDto retry(@PathVariable UUID workspaceId, @PathVariable UUID eventId) {
        return service.retry(workspaceId, eventId, CurrentUser.id());
    }
}
