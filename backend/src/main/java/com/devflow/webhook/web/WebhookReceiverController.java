package com.devflow.webhook.web;

import com.devflow.common.ratelimit.ClientIpResolver;
import com.devflow.config.DevFlowProperties;
import com.devflow.webhook.service.WebhookReceiverService;
import com.devflow.webhook.service.WebhookReceiverService.ReceiveResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public endpoint that external systems POST webhooks to. No user authentication: trust comes
 * from the HMAC signature. Reads the raw body itself so the signature is checked over the exact
 * bytes sent, and so oversized payloads are refused before being buffered.
 */
@RestController
public class WebhookReceiverController {

    private final WebhookReceiverService receiver;
    private final ClientIpResolver ipResolver;
    private final int maxBytes;

    public WebhookReceiverController(WebhookReceiverService receiver, ClientIpResolver ipResolver,
                                     DevFlowProperties properties) {
        this.receiver = receiver;
        this.ipResolver = ipResolver;
        this.maxBytes = properties.webhooks().maxPayloadBytes();
    }

    @PostMapping("/api/hooks/{publicId}")
    public ResponseEntity<Map<String, Object>> receive(@PathVariable String publicId, HttpServletRequest request)
            throws IOException {
        if (publicId.length() > 64) {
            return ResponseEntity.status(404).body(Map.of("error", "not_found"));
        }
        if (request.getContentLengthLong() > maxBytes) {
            return ResponseEntity.status(413).body(Map.of("error", "payload_too_large", "maxBytes", maxBytes));
        }
        byte[] body;
        try (InputStream in = request.getInputStream()) {
            body = in.readNBytes(maxBytes + 1);
        }
        if (body.length > maxBytes) {
            return ResponseEntity.status(413).body(Map.of("error", "payload_too_large", "maxBytes", maxBytes));
        }
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name, request.getHeader(name));
        }
        ReceiveResult result = receiver.receive(publicId, WebhookReceiverService.normalize(headers), body,
                ipResolver.resolve(request));

        Map<String, Object> response = new LinkedHashMap<>();
        return switch (result.outcome()) {
            case NOT_FOUND -> ResponseEntity.status(404).body(Map.of("error", "not_found"));
            case REJECTED -> {
                response.put("error", "invalid_signature");
                response.put("message", result.message());
                yield ResponseEntity.status(401).body(response);
            }
            case DUPLICATE -> {
                response.put("status", "duplicate");
                response.put("eventId", result.eventId());
                yield ResponseEntity.ok(response);
            }
            case ACCEPTED -> {
                response.put("status", result.status());
                response.put("eventId", result.eventId());
                yield ResponseEntity.accepted().body(response);
            }
        };
    }
}
