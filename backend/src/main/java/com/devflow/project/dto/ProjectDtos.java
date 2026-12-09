package com.devflow.project.dto;

import com.devflow.auth.dto.AuthDtos.UserSummary;
import com.devflow.project.domain.Project;
import com.devflow.project.domain.ProjectMember;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class ProjectDtos {

    private ProjectDtos() {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 4000) String description,
            Project.Status status) {
    }

    public record UpdateProjectRequest(
            @Size(min = 1, max = 120) String name,
            @Size(max = 4000) String description,
            Project.Status status) {
    }

    public record ProjectDto(UUID id, UUID workspaceId, String name, String description, Project.Status status,
                             UserSummary createdBy, Map<String, Long> taskCounts, long totalTasks,
                             Instant createdAt, Instant updatedAt) {
    }

    public record AddProjectMemberRequest(@NotNull UUID userId, ProjectMember.Role role) {
    }

    public record ProjectMemberDto(UUID id, UserSummary user, ProjectMember.Role role, Instant addedAt) {
    }
}
