package com.devflow.dashboard;

import com.devflow.activity.ActivityService;
import com.devflow.activity.ActivityService.ActivityDto;
import com.devflow.ai.dto.AiDtos.StatusDto;
import com.devflow.ai.service.AiConfigService;
import com.devflow.apiclient.repository.ApiCollectionRepository;
import com.devflow.apiclient.repository.ApiRequestRepository;
import com.devflow.github.dto.GithubDtos.ConnectionDto;
import com.devflow.github.repository.GithubRepositoryRepository;
import com.devflow.github.service.GithubService;
import com.devflow.monitoring.ApiExecutionLogRepository;
import com.devflow.monitoring.MonitoringDtos.LogSummaryDto;
import com.devflow.monitoring.MonitoringService;
import com.devflow.project.repository.ProjectRepository;
import com.devflow.task.domain.Task;
import com.devflow.task.repository.TaskRepository;
import com.devflow.webhook.dto.WebhookDtos.EventSummaryDto;
import com.devflow.webhook.repository.WebhookEndpointRepository;
import com.devflow.webhook.service.WebhookService;
import com.devflow.workspace.domain.WorkspaceMember;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.repository.WorkspaceMemberRepository;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Aggregates real workspace data for the dashboard in a single round-trip. */
@Service
public class DashboardService {

    public record TaskStats(long total, Map<Task.Status, Long> byStatus, long overdue, long assignedToMe) {
    }

    public record ApiStats(long collections, long requests, long callsLast7Days, long failedLast7Days,
                           double successRateLast7Days, double avgDurationMsLast7Days, List<LogSummaryDto> recentCalls) {
    }

    public record WebhookStats(long endpoints, List<EventSummaryDto> recentEvents) {
    }

    public record GithubStats(ConnectionDto connection, long repositories) {
    }

    public record DashboardDto(UUID workspaceId, String workspaceName, WorkspaceRole myRole, long members, long projects,
                               TaskStats tasks, ApiStats api, WebhookStats webhooks, GithubStats github, StatusDto ai,
                               List<ActivityDto> recentActivity) {
    }

    private final WorkspaceAccessService access;
    private final WorkspaceMemberRepository members;
    private final ProjectRepository projects;
    private final TaskRepository tasks;
    private final ApiCollectionRepository collections;
    private final ApiRequestRepository requests;
    private final ApiExecutionLogRepository logs;
    private final WebhookEndpointRepository webhookEndpoints;
    private final WebhookService webhookService;
    private final GithubService githubService;
    private final GithubRepositoryRepository githubRepos;
    private final AiConfigService aiConfig;
    private final ActivityService activity;

    public DashboardService(WorkspaceAccessService access, WorkspaceMemberRepository members, ProjectRepository projects,
                            TaskRepository tasks, ApiCollectionRepository collections, ApiRequestRepository requests,
                            ApiExecutionLogRepository logs, WebhookEndpointRepository webhookEndpoints,
                            WebhookService webhookService, GithubService githubService,
                            GithubRepositoryRepository githubRepos, AiConfigService aiConfig, ActivityService activity) {
        this.access = access;
        this.members = members;
        this.projects = projects;
        this.tasks = tasks;
        this.collections = collections;
        this.requests = requests;
        this.logs = logs;
        this.webhookEndpoints = webhookEndpoints;
        this.webhookService = webhookService;
        this.githubService = githubService;
        this.githubRepos = githubRepos;
        this.aiConfig = aiConfig;
        this.activity = activity;
    }

    @Transactional(readOnly = true)
    public DashboardDto get(UUID workspaceId, UUID userId) {
        WorkspaceMember me = access.require(workspaceId, userId, WorkspaceRole.VIEWER);

        Map<Task.Status, Long> byStatus = new LinkedHashMap<>();
        for (Task.Status s : Task.Status.values()) {
            byStatus.put(s, 0L);
        }
        long totalTasks = 0;
        for (Object[] row : tasks.countByStatus(workspaceId)) {
            long c = ((Number) row[1]).longValue();
            byStatus.put((Task.Status) row[0], c);
            totalTasks += c;
        }
        TaskStats taskStats = new TaskStats(totalTasks, byStatus,
                tasks.countOverdue(workspaceId, LocalDate.now(ZoneOffset.UTC)),
                tasks.countOpenAssignedTo(workspaceId, userId));

        List<UUID> collectionIds = collections.findByWorkspaceIdOrderByNameAsc(workspaceId).stream()
                .map(c -> c.getId()).toList();
        long requestCount = collectionIds.isEmpty() ? 0 : requests.countByCollectionIds(collectionIds).stream()
                .mapToLong(r -> ((Number) r[1]).longValue()).sum();
        Object[] summary = logs.summary(workspaceId, Instant.now().minus(Duration.ofDays(7))).getFirst();
        long calls = num(summary[0]);
        long ok = num(summary[1]);
        double avg = summary[2] == null ? 0 : Math.round(((Number) summary[2]).doubleValue() * 10) / 10.0;
        List<LogSummaryDto> recentCalls = logs.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId, PageRequest.of(0, 5))
                .stream().map(MonitoringService::toSummary).toList();
        ApiStats apiStats = new ApiStats(collectionIds.size(), requestCount, calls, calls - ok,
                calls == 0 ? 0 : Math.round(1000.0 * ok / calls) / 10.0, avg, recentCalls);

        WebhookStats webhookStats = new WebhookStats(webhookEndpoints.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId).size(),
                webhookService.recentEvents(workspaceId, 5));

        GithubStats githubStats = new GithubStats(githubService.connection(workspaceId, userId),
                githubRepos.findByWorkspaceIdOrderByFullNameAsc(workspaceId).size());

        return new DashboardDto(workspaceId, me.getWorkspace().getName(), me.getRole(),
                members.countByWorkspaceId(workspaceId), projects.countByWorkspaceId(workspaceId),
                taskStats, apiStats, webhookStats, githubStats, aiConfig.status(workspaceId, userId),
                activity.list(workspaceId, null, 0, 10).items());
    }

    private static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }
}
