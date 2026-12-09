package com.devflow.monitoring;

import com.devflow.common.error.ApiException;
import com.devflow.common.web.PageResponse;
import com.devflow.monitoring.MonitoringDtos.DailyPoint;
import com.devflow.monitoring.MonitoringDtos.EndpointStat;
import com.devflow.monitoring.MonitoringDtos.LogDetailDto;
import com.devflow.monitoring.MonitoringDtos.LogSummaryDto;
import com.devflow.monitoring.MonitoringDtos.MetricsDto;
import com.devflow.monitoring.MonitoringDtos.StatusCount;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class MonitoringService {

    /** Search filters for execution logs. */
    public record LogFilter(Integer statusCode, String statusClass, Boolean success, String method, String host,
                            String q, UUID requestId, Instant from, Instant to) {
    }

    private final ApiExecutionLogRepository logs;
    private final WorkspaceAccessService access;

    public MonitoringService(ApiExecutionLogRepository logs, WorkspaceAccessService access) {
        this.logs = logs;
        this.access = access;
    }

    @Transactional
    public ApiExecutionLog save(ApiExecutionLog log) {
        return logs.save(log);
    }

    @Transactional(readOnly = true)
    public PageResponse<LogSummaryDto> search(UUID workspaceId, UUID userId, LogFilter f, int page, int size) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Specification<ApiExecutionLog> spec = (r, q, cb) -> cb.equal(r.get("workspaceId"), workspaceId);
        if (f.statusCode() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("statusCode"), f.statusCode()));
        }
        if (f.statusClass() != null && f.statusClass().matches("[1-5]xx")) {
            int base = (f.statusClass().charAt(0) - '0') * 100;
            spec = spec.and((r, q, cb) -> cb.between(r.get("statusCode"), base, base + 99));
        } else if ("error".equalsIgnoreCase(f.statusClass())) {
            spec = spec.and((r, q, cb) -> cb.isNull(r.get("statusCode")));
        }
        if (f.success() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("success"), f.success()));
        }
        if (f.method() != null && !f.method().isBlank()) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("method"), f.method().toUpperCase(Locale.ROOT)));
        }
        if (f.host() != null && !f.host().isBlank()) {
            spec = spec.and((r, q, cb) -> cb.equal(cb.lower(r.get("host")), f.host().toLowerCase(Locale.ROOT)));
        }
        if (f.requestId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("requestId"), f.requestId()));
        }
        if (f.q() != null && !f.q().isBlank()) {
            String like = "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((r, q, cb) -> cb.or(
                    cb.like(cb.lower(r.get("url")), like, '\\'),
                    cb.like(cb.lower(cb.coalesce(r.get("errorMessage"), "")), like, '\\')));
        }
        if (f.from() != null) {
            spec = spec.and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("createdAt"), f.from()));
        }
        if (f.to() != null) {
            spec = spec.and((r, q, cb) -> cb.lessThan(r.get("createdAt"), f.to()));
        }
        var result = logs.findAll(spec, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100),
                Sort.by(Sort.Direction.DESC, "createdAt")));
        return PageResponse.of(result, MonitoringService::toSummary);
    }

    @Transactional(readOnly = true)
    public LogDetailDto get(UUID workspaceId, UUID userId, UUID logId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return toDetail(load(workspaceId, logId));
    }

    @Transactional(readOnly = true)
    public ApiExecutionLog load(UUID workspaceId, UUID logId) {
        return logs.findByIdAndWorkspaceId(logId, workspaceId).orElseThrow(() -> ApiException.notFound("Execution log"));
    }

    @Transactional(readOnly = true)
    public MetricsDto metrics(UUID workspaceId, UUID userId, int days) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        int d = Math.clamp(days, 1, 90);
        Instant since = Instant.now().minus(Duration.ofDays(d));
        Object[] s = logs.summary(workspaceId, since).getFirst();
        long total = num(s[0]).longValue();
        long ok = num(s[1]).longValue();
        List<DailyPoint> daily = logs.daily(workspaceId, since).stream()
                .map(r -> new DailyPoint((String) r[0], num(r[1]).longValue(), num(r[2]).longValue(),
                        num(r[1]).longValue() - num(r[2]).longValue(), round(num(r[3]).doubleValue())))
                .toList();
        List<StatusCount> statuses = logs.statusDistribution(workspaceId, since).stream()
                .map(r -> new StatusCount(num(r[0]).intValue(), num(r[1]).longValue())).toList();
        List<EndpointStat> endpoints = logs.topEndpoints(workspaceId, since).stream()
                .map(r -> new EndpointStat((String) r[0], (String) r[1], (String) r[2], num(r[3]).longValue(),
                        num(r[4]).longValue(), round(num(r[5]).doubleValue())))
                .toList();
        double rate = total == 0 ? 0 : round(100.0 * ok / total);
        return new MetricsDto(d, total, ok, total - ok, rate, round(num(s[2]).doubleValue()),
                round(num(s[3]).doubleValue()), daily, statuses, endpoints);
    }

    public static LogSummaryDto toSummary(ApiExecutionLog l) {
        return new LogSummaryDto(l.getId(), l.getRequestId(), l.getMethod(), l.getUrl(), l.getHost(), l.getPath(),
                l.getStatusCode(), l.isSuccess(), l.getErrorMessage(), l.getDurationMs(), l.getResponseSizeBytes(),
                l.getCreatedAt());
    }

    public static LogDetailDto toDetail(ApiExecutionLog l) {
        return new LogDetailDto(l.getId(), l.getRequestId(), l.getExecutedBy(), l.getMethod(), l.getUrl(),
                l.getHost(), l.getPath(), l.getRequestHeaders(), l.getRequestBody(), l.getStatusCode(), l.isSuccess(),
                l.getErrorMessage(), l.getDurationMs(), l.getResponseSizeBytes(), l.getResponseHeaders(),
                l.getResponseBodyPreview(), l.isResponseTruncated(), l.getCreatedAt());
    }

    private static Number num(Object o) {
        return o == null ? 0 : (Number) o;
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
