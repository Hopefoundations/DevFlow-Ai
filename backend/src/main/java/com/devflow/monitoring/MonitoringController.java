package com.devflow.monitoring;

import com.devflow.common.security.CurrentUser;
import com.devflow.common.web.PageResponse;
import com.devflow.monitoring.MonitoringDtos.LogDetailDto;
import com.devflow.monitoring.MonitoringDtos.LogSummaryDto;
import com.devflow.monitoring.MonitoringDtos.MetricsDto;
import com.devflow.monitoring.MonitoringService.LogFilter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/monitoring")
public class MonitoringController {

    private final MonitoringService service;

    public MonitoringController(MonitoringService service) {
        this.service = service;
    }

    /** Searchable execution history. statusClass accepts 2xx/3xx/4xx/5xx or "error" (no response). */
    @GetMapping("/logs")
    public PageResponse<LogSummaryDto> logs(@PathVariable UUID workspaceId,
                                            @RequestParam(required = false) Integer statusCode,
                                            @RequestParam(required = false) String statusClass,
                                            @RequestParam(required = false) Boolean success,
                                            @RequestParam(required = false) String method,
                                            @RequestParam(required = false) String host,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) UUID requestId,
                                            @RequestParam(required = false) Instant from,
                                            @RequestParam(required = false) Instant to,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "25") int size) {
        return service.search(workspaceId, CurrentUser.id(),
                new LogFilter(statusCode, statusClass, success, method, host, q, requestId, from, to), page, size);
    }

    @GetMapping("/logs/{logId}")
    public LogDetailDto log(@PathVariable UUID workspaceId, @PathVariable UUID logId) {
        return service.get(workspaceId, CurrentUser.id(), logId);
    }

    @GetMapping("/metrics")
    public MetricsDto metrics(@PathVariable UUID workspaceId, @RequestParam(defaultValue = "7") int days) {
        return service.metrics(workspaceId, CurrentUser.id(), days);
    }
}
