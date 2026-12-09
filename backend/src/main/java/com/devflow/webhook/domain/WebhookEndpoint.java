package com.devflow.webhook.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * An inbound webhook URL. {@code direction} is fixed to INBOUND in the MVP; the column exists so
 * outbound webhooks can be added later without a breaking schema change.
 */
@Getter
@Setter
@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint extends BaseEntity {

    public enum SignatureScheme {
        /** DevFlow scheme: X-DevFlow-Timestamp + X-DevFlow-Signature: v1=HMAC_SHA256(secret, timestamp + "." + body). */
        DEVFLOW_HMAC_SHA256,
        /** GitHub scheme: X-Hub-Signature-256: sha256=HMAC_SHA256(secret, body). */
        GITHUB_HMAC_SHA256
    }

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(nullable = false, length = 10)
    private String direction = "INBOUND";

    @Column(name = "public_id", nullable = false, unique = true, length = 64)
    private String publicId;

    @Column(name = "encrypted_secret", nullable = false, columnDefinition = "text")
    private String encryptedSecret;

    @Enumerated(EnumType.STRING)
    @Column(name = "signature_scheme", nullable = false, length = 30)
    private SignatureScheme signatureScheme;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "last_received_at")
    private Instant lastReceivedAt;

    @Column(name = "created_by")
    private UUID createdBy;
}
