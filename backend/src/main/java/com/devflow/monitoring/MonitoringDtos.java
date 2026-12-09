package com.devflow.monitoring;

import com.devflow.common.web.KeyValue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MonitoringDtos {

    private MonitoringDtos() {
    }

    public record LogSummaryDto(UUID id, UUID requestId, String method, String url, String host, String path,
                                Integer statusCode, boolean success, String errorMessage, long durationMs,
                                long responseSizeBytes, Instant createdAt) {
    }

    public record LogDetailDto(UUID id, UUID requestId, UUID executedBy, String method, String url, String host,
                               String path, List<KeyValue> requestHeaders, String requestBody, Integer statusCode,
                               boolean success, String errorMessage, long durationMs, long responseSizeBytes,
                               List<KeyValue> responseHeaders, String responseBodyPreview,
                               boolean responseTruncated, Instant createdAt) {
    }

    public record DailyPoint(String day, long total, long successes, long failures, double avgDurationMs) {
    }

    public record StatusCount(int statusCode, long count) {
    }

    public record EndpointStat(String method, String host, String path, long total, long failures,
                               double avgDurationMs) {
    }

    public record MetricsDto(int days, long total, long successes, long failures, double successRate,
                             double avgDurationMs, double p95DurationMs, List<DailyPoint> daily,
                             List<StatusCount> statusCodes, List<EndpointStat> topEndpoints) {
    }
}
