package com.devflow.activity;

import com.devflow.auth.domain.User;
import com.devflow.auth.dto.AuthDtos.UserSummary;
import com.devflow.auth.service.UserMapper;
import com.devflow.common.web.PageResponse;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class ActivityService {

    public record ActivityDto(UUID id, UUID projectId, UserSummary actor, String action, String entityType,
                              UUID entityId, String summary, Instant createdAt) {
    }

    private final ActivityLogRepository repository;
    private final EntityManager entityManager;

    public ActivityService(ActivityLogRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    /** Records an activity entry in the caller's transaction. */
    @Transactional
    public void record(UUID workspaceId, UUID projectId, UUID actorId, String action, String entityType,
                       UUID entityId, String summary) {
        ActivityLog log = new ActivityLog();
        log.setWorkspaceId(workspaceId);
        log.setProjectId(projectId);
        log.setActor(actorId == null ? null : entityManager.getReference(User.class, actorId));
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setSummary(summary.length() > 500 ? summary.substring(0, 497) + "..." : summary);
        repository.save(log);
    }

    /** Caller must have already checked workspace access. */
    @Transactional(readOnly = true)
    public PageResponse<ActivityDto> list(UUID workspaceId, UUID projectId, int page, int size) {
        PageRequest pr = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
        var result = projectId == null
                ? repository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId, pr)
                : repository.findByWorkspaceIdAndProjectIdOrderByCreatedAtDesc(workspaceId, projectId, pr);
        return PageResponse.of(result, this::toDto);
    }

    private ActivityDto toDto(ActivityLog a) {
        return new ActivityDto(a.getId(), a.getProjectId(), UserMapper.toSummary(a.getActor()), a.getAction(),
                a.getEntityType(), a.getEntityId(), a.getSummary(), a.getCreatedAt());
    }
}
