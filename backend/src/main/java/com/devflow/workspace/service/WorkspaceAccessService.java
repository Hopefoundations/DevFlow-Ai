package com.devflow.workspace.service;

import com.devflow.common.error.ApiException;
import com.devflow.workspace.domain.WorkspaceMember;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.repository.WorkspaceMemberRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * The single place that enforces workspace-level data isolation.
 *
 * <p>Every service that touches workspace-scoped data calls {@link #require} first.
 * Non-members get 404 (not 403) so the API does not even reveal that a workspace exists.
 */
@Service
public class WorkspaceAccessService {

    private final WorkspaceMemberRepository members;

    public WorkspaceAccessService(WorkspaceMemberRepository members) {
        this.members = members;
    }

    @Transactional(readOnly = true)
    public WorkspaceMember require(UUID workspaceId, UUID userId, WorkspaceRole minimumRole) {
        WorkspaceMember member = members.findByWorkspaceIdAndUserId(workspaceId, userId)
                .orElseThrow(() -> ApiException.notFound("Workspace"));
        if (!member.getRole().atLeast(minimumRole)) {
            throw ApiException.forbidden("This action requires the " + minimumRole + " role in this workspace");
        }
        return member;
    }

    @Transactional(readOnly = true)
    public boolean isMember(UUID workspaceId, UUID userId) {
        return members.existsByWorkspaceIdAndUserId(workspaceId, userId);
    }
}
