package com.devflow.project.service;

import com.devflow.activity.ActivityService;
import com.devflow.auth.repository.UserRepository;
import com.devflow.auth.service.UserMapper;
import com.devflow.common.error.ApiException;
import com.devflow.project.domain.Project;
import com.devflow.project.domain.ProjectMember;
import com.devflow.project.dto.ProjectDtos.AddProjectMemberRequest;
import com.devflow.project.dto.ProjectDtos.CreateProjectRequest;
import com.devflow.project.dto.ProjectDtos.ProjectDto;
import com.devflow.project.dto.ProjectDtos.ProjectMemberDto;
import com.devflow.project.dto.ProjectDtos.UpdateProjectRequest;
import com.devflow.project.repository.ProjectMemberRepository;
import com.devflow.project.repository.ProjectRepository;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.repository.WorkspaceRepository;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ProjectService {

    private static final List<String> STATUSES = List.of("BACKLOG", "TODO", "IN_PROGRESS", "IN_REVIEW", "DONE");

    private final ProjectRepository projects;
    private final ProjectMemberRepository projectMembers;
    private final WorkspaceRepository workspaces;
    private final UserRepository users;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public ProjectService(ProjectRepository projects, ProjectMemberRepository projectMembers,
                          WorkspaceRepository workspaces, UserRepository users,
                          WorkspaceAccessService access, ActivityService activity) {
        this.projects = projects;
        this.projectMembers = projectMembers;
        this.workspaces = workspaces;
        this.users = users;
        this.access = access;
        this.activity = activity;
    }

    @Transactional(readOnly = true)
    public List<ProjectDto> list(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Map<UUID, Map<String, Long>> counts = taskCounts(workspaceId);
        return projects.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .map(p -> toDto(p, counts.get(p.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProjectDto get(UUID workspaceId, UUID projectId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return toDto(load(workspaceId, projectId), taskCounts(workspaceId).get(projectId));
    }

    @Transactional
    public ProjectDto create(UUID workspaceId, UUID userId, CreateProjectRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        String name = request.name().trim();
        if (projects.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
            throw ApiException.conflict("A project with this name already exists in the workspace");
        }
        Project p = new Project();
        p.setWorkspace(workspaces.getReferenceById(workspaceId));
        p.setName(name);
        p.setDescription(request.description());
        p.setStatus(request.status() == null ? Project.Status.ACTIVE : request.status());
        p.setCreatedBy(users.getReferenceById(userId));
        projects.save(p);

        ProjectMember lead = new ProjectMember();
        lead.setProject(p);
        lead.setUser(users.getReferenceById(userId));
        lead.setRole(ProjectMember.Role.LEAD);
        projectMembers.save(lead);

        activity.record(workspaceId, p.getId(), userId, "project.created", "PROJECT", p.getId(),
                "Created project \"" + p.getName() + "\"");
        return toDto(p, null);
    }

    @Transactional
    public ProjectDto update(UUID workspaceId, UUID projectId, UUID userId, UpdateProjectRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Project p = load(workspaceId, projectId);
        if (request.name() != null && !request.name().trim().equalsIgnoreCase(p.getName())) {
            String name = request.name().trim();
            if (name.isEmpty()) {
                throw ApiException.badRequest("Name must not be blank");
            }
            if (projects.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
                throw ApiException.conflict("A project with this name already exists in the workspace");
            }
            p.setName(name);
        }
        if (request.description() != null) {
            p.setDescription(request.description());
        }
        if (request.status() != null && request.status() != p.getStatus()) {
            activity.record(workspaceId, projectId, userId, "project.status_changed", "PROJECT", projectId,
                    "Changed status of \"" + p.getName() + "\" from " + p.getStatus() + " to " + request.status());
            p.setStatus(request.status());
        } else {
            activity.record(workspaceId, projectId, userId, "project.updated", "PROJECT", projectId,
                    "Updated project \"" + p.getName() + "\"");
        }
        return toDto(p, taskCounts(workspaceId).get(projectId));
    }

    @Transactional
    public void delete(UUID workspaceId, UUID projectId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        Project p = load(workspaceId, projectId);
        activity.record(workspaceId, null, userId, "project.deleted", "PROJECT", projectId,
                "Deleted project \"" + p.getName() + "\"");
        projects.delete(p);
    }

    // ---------- project members ----------

    @Transactional(readOnly = true)
    public List<ProjectMemberDto> listMembers(UUID workspaceId, UUID projectId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        load(workspaceId, projectId);
        return projectMembers.findByProjectIdOrderByCreatedAtAsc(projectId).stream().map(this::toMemberDto).toList();
    }

    @Transactional
    public ProjectMemberDto addMember(UUID workspaceId, UUID projectId, UUID userId, AddProjectMemberRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Project p = load(workspaceId, projectId);
        if (!access.isMember(workspaceId, request.userId())) {
            throw ApiException.badRequest("Only workspace members can be added to a project");
        }
        if (projectMembers.existsByProjectIdAndUserId(projectId, request.userId())) {
            throw ApiException.conflict("User is already a project member");
        }
        ProjectMember m = new ProjectMember();
        m.setProject(p);
        m.setUser(users.findById(request.userId()).orElseThrow(() -> ApiException.notFound("User")));
        m.setRole(request.role() == null ? ProjectMember.Role.MEMBER : request.role());
        projectMembers.save(m);
        activity.record(workspaceId, projectId, userId, "project.member_added", "PROJECT", projectId,
                "Added " + m.getUser().getDisplayName() + " to \"" + p.getName() + "\"");
        return toMemberDto(m);
    }

    @Transactional
    public void removeMember(UUID workspaceId, UUID projectId, UUID memberId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        load(workspaceId, projectId);
        ProjectMember m = projectMembers.findById(memberId)
                .filter(pm -> pm.getProject().getId().equals(projectId))
                .orElseThrow(() -> ApiException.notFound("Project member"));
        projectMembers.delete(m);
    }

    /** Ensures a project belongs to the workspace (prevents cross-workspace id guessing). */
    @Transactional(readOnly = true)
    public Project load(UUID workspaceId, UUID projectId) {
        return projects.findByIdAndWorkspaceId(projectId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Project"));
    }

    private Map<UUID, Map<String, Long>> taskCounts(UUID workspaceId) {
        Map<UUID, Map<String, Long>> result = new HashMap<>();
        for (Object[] row : projects.countTasksByProjectAndStatus(workspaceId)) {
            result.computeIfAbsent(UUID.fromString((String) row[0]), k -> new HashMap<>())
                    .put((String) row[1], ((Number) row[2]).longValue());
        }
        return result;
    }

    private ProjectDto toDto(Project p, Map<String, Long> counts) {
        Map<String, Long> ordered = new LinkedHashMap<>();
        long total = 0;
        for (String s : STATUSES) {
            long c = counts == null ? 0 : counts.getOrDefault(s, 0L);
            ordered.put(s, c);
            total += c;
        }
        return new ProjectDto(p.getId(), p.getWorkspace().getId(), p.getName(), p.getDescription(), p.getStatus(),
                UserMapper.toSummary(p.getCreatedBy()), ordered, total, p.getCreatedAt(), p.getUpdatedAt());
    }

    private ProjectMemberDto toMemberDto(ProjectMember m) {
        return new ProjectMemberDto(m.getId(), UserMapper.toSummary(m.getUser()), m.getRole(), m.getCreatedAt());
    }
}
