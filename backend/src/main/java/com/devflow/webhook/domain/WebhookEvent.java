package com.devflow.webhook.domain;

import com.devflow.common.persistence.BaseEntity;
import com.devflow.common.web.KeyValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One delivery received on a webhook endpoint (accepted or rejected). */
@Getter
@Setter
@Entity
@Table(name = "webhook_events")
public class WebhookEvent extends BaseEntity {

    public enum Status { RECEIVED, PROCESSING, PROCESSED, FAILED, REJECTED }

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "event_type")
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<KeyValue> headers = new ArrayList<>();

    @Column(columnDefinition = "text")
    private String payload;

    @Column(name = "payload_size", nullable = false)
    private int payloadSize;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "duplicate_count", nullable = false)
    private int duplicateCount;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "source_ip", length = 64)
    private String sourceIp;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
}
