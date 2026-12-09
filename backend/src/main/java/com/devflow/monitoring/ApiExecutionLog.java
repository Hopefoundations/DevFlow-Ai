package com.devflow.monitoring;

import com.devflow.common.persistence.BaseEntity;
import com.devflow.common.web.KeyValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One executed API request. Credentials are redacted before this is saved. */
@Getter
@Setter
@Entity
@Table(name = "api_execution_logs")
public class ApiExecutionLog extends BaseEntity {

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "request_id")
    private UUID requestId;

    @Column(name = "executed_by")
    private UUID executedBy;

    @Column(nullable = false, length = 10)
    private String method;

    @Column(nullable = false, length = 4000)
    private String url;

    @Column(nullable = false)
    private String host;

    @Column(nullable = false, length = 2000)
    private String path;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_headers", nullable = false, columnDefinition = "jsonb")
    private List<KeyValue> requestHeaders = new ArrayList<>();

    @Column(name = "request_body", columnDefinition = "text")
    private String requestBody;

    @Column(name = "status_code")
    private Integer statusCode;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "response_size_bytes", nullable = false)
    private long responseSizeBytes;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_headers", nullable = false, columnDefinition = "jsonb")
    private List<KeyValue> responseHeaders = new ArrayList<>();

    @Column(name = "response_body_preview", columnDefinition = "text")
    private String responseBodyPreview;

    @Column(name = "response_truncated", nullable = false)
    private boolean responseTruncated;
}
