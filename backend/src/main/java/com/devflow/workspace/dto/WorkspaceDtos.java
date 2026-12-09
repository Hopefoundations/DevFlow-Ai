package com.devflow.workspace.dto;

import com.devflow.auth.dto.AuthDtos.UserSummary;
import com.devflow.workspace.domain.WorkspaceRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class WorkspaceDtos {

    private WorkspaceDtos() {
    }

    public record CreateWorkspaceRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 1000) String description) {
    }

    public record UpdateWorkspaceRequest(
            @Size(min = 1, max = 100) String name,
            @Size(max = 1000) String description) {
    }

    public record WorkspaceDto(UUID id, String name, String description, UserSummary owner,
                               WorkspaceRole myRole, long memberCount, Instant createdAt, Instant updatedAt) {
    }

    public record AddMemberRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotNull WorkspaceRole role) {
    }

    public record UpdateMemberRequest(@NotNull WorkspaceRole role) {
    }

    public record MemberDto(UUID id, UserSummary user, WorkspaceRole role, Instant joinedAt) {
    }
}
