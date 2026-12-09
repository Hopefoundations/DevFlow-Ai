package com.devflow.workspace.service;

import com.devflow.activity.ActivityService;
import com.devflow.auth.domain.User;
import com.devflow.auth.repository.UserRepository;
import com.devflow.auth.service.AuthService;
import com.devflow.auth.service.UserMapper;
import com.devflow.auth.service.UserRegisteredEvent;
import com.devflow.common.error.ApiException;
import com.devflow.workspace.domain.Workspace;
import com.devflow.workspace.domain.WorkspaceMember;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.dto.WorkspaceDtos.AddMemberRequest;
import com.devflow.workspace.dto.WorkspaceDtos.CreateWorkspaceRequest;
import com.devflow.workspace.dto.WorkspaceDtos.MemberDto;
import com.devflow.workspace.dto.WorkspaceDtos.UpdateMemberRequest;
import com.devflow.workspace.dto.WorkspaceDtos.UpdateWorkspaceRequest;
import com.devflow.workspace.dto.WorkspaceDtos.WorkspaceDto;
import com.devflow.workspace.repository.WorkspaceMemberRepository;
import com.devflow.workspace.repository.WorkspaceRepository;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaces;
    private final WorkspaceMemberRepository members;
    private final UserRepository users;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public WorkspaceService(WorkspaceRepository workspaces, WorkspaceMemberRepository members, UserRepository users,
                            WorkspaceAccessService access, ActivityService activity) {
        this.workspaces = workspaces;
        this.members = members;
        this.users = users;
        this.access = access;
        this.activity = activity;
    }

    /** Every new user gets a personal workspace so the app is usable immediately. */
    @EventListener
    @Transactional
    public void onUserRegistered(UserRegisteredEvent event) {
        create(event.userId(), new CreateWorkspaceRequest(event.displayName() + "'s Workspace",
                "Personal workspace created at sign-up"));
    }

    @Transactional(readOnly = true)
    public List<WorkspaceDto> listMine(UUID userId) {
        List<WorkspaceMember> memberships = members.findByUserIdOrderByCreatedAtAsc(userId);
        List<UUID> ids = memberships.stream().map(m -> m.getWorkspace().getId()).toList();
        Map<UUID, Long> counts = new HashMap<>();
        if (!ids.isEmpty()) {
            members.countByWorkspaceIds(ids).forEach(row -> counts.put((UUID) row[0], (Long) row[1]));
        }
        return memberships.stream()
                .map(m -> toDto(m.getWorkspace(), m.getRole(), counts.getOrDefault(m.getWorkspace().getId(), 0L)))
                .toList();
    }

    @Transactional
    public WorkspaceDto create(UUID userId, CreateWorkspaceRequest request) {
        User owner = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        Workspace ws = new Workspace();
        ws.setName(request.name().trim());
        ws.setDescription(request.description());
        ws.setOwner(owner);
        workspaces.save(ws);

        WorkspaceMember m = new WorkspaceMember();
        m.setWorkspace(ws);
        m.setUser(owner);
        m.setRole(WorkspaceRole.OWNER);
        members.save(m);

        activity.record(ws.getId(), null, userId, "workspace.created", "WORKSPACE", ws.getId(),
                "Created workspace \"" + ws.getName() + "\"");
        return toDto(ws, WorkspaceRole.OWNER, 1);
    }

    @Transactional(readOnly = true)
    public WorkspaceDto get(UUID workspaceId, UUID userId) {
        WorkspaceMember me = access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Workspace ws = load(workspaceId);
        return toDto(ws, me.getRole(), members.countByWorkspaceId(workspaceId));
    }

    @Transactional
    public WorkspaceDto update(UUID workspaceId, UUID userId, UpdateWorkspaceRequest request) {
        WorkspaceMember me = access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        Workspace ws = load(workspaceId);
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw ApiException.badRequest("Name must not be blank");
            }
            ws.setName(request.name().trim());
        }
        if (request.description() != null) {
            ws.setDescription(request.description());
        }
        activity.record(workspaceId, null, userId, "workspace.updated", "WORKSPACE", workspaceId, "Updated workspace settings");
        return toDto(ws, me.getRole(), members.countByWorkspaceId(workspaceId));
    }

    @Transactional
    public void delete(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.OWNER);
        workspaces.deleteById(workspaceId); // ON DELETE CASCADE removes all workspace data
    }

    // ---------------- Members ----------------

    @Transactional(readOnly = true)
    public List<MemberDto> listMembers(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return members.findByWorkspaceIdOrderByCreatedAtAsc(workspaceId).stream().map(this::toMemberDto).toList();
    }

    /**
     * Adds an existing DevFlow user to the workspace by email. (Email-based invitations for
     * people without an account are a planned feature; there is no mail server in the MVP.)
     */
    @Transactional
    public MemberDto addMember(UUID workspaceId, UUID userId, AddMemberRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        if (request.role() == WorkspaceRole.OWNER) {
            throw ApiException.badRequest("A workspace has exactly one owner; choose ADMIN, MEMBER or VIEWER");
        }
        User invitee = users.findByEmail(AuthService.normalizeEmail(request.email()))
                .orElseThrow(() -> ApiException.badRequest("No DevFlow account uses that email. Ask them to register first."));
        if (members.existsByWorkspaceIdAndUserId(workspaceId, invitee.getId())) {
            throw ApiException.conflict("That user is already a member of this workspace");
        }
        WorkspaceMember m = new WorkspaceMember();
        m.setWorkspace(load(workspaceId));
        m.setUser(invitee);
        m.setRole(request.role());
        members.save(m);
        activity.record(workspaceId, null, userId, "member.added", "MEMBER", invitee.getId(),
                "Added " + invitee.getDisplayName() + " as " + request.role());
        return toMemberDto(m);
    }

    @Transactional
    public MemberDto updateMember(UUID workspaceId, UUID memberId, UUID userId, UpdateMemberRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        WorkspaceMember target = loadMember(workspaceId, memberId);
        if (target.getRole() == WorkspaceRole.OWNER || request.role() == WorkspaceRole.OWNER) {
            throw ApiException.badRequest("The owner role cannot be assigned or changed");
        }
        target.setRole(request.role());
        activity.record(workspaceId, null, userId, "member.role_changed", "MEMBER", target.getUser().getId(),
                "Changed " + target.getUser().getDisplayName() + "'s role to " + request.role());
        return toMemberDto(target);
    }

    /** Admins can remove members; any non-owner member can remove themselves (leave). */
    @Transactional
    public void removeMember(UUID workspaceId, UUID memberId, UUID userId) {
        WorkspaceMember target = loadMember(workspaceId, memberId);
        boolean self = target.getUser().getId().equals(userId);
        if (!self) {
            access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        } else {
            access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        }
        if (target.getRole() == WorkspaceRole.OWNER) {
            throw ApiException.badRequest("The workspace owner cannot be removed");
        }
        members.delete(target);
        activity.record(workspaceId, null, userId, "member.removed", "MEMBER", target.getUser().getId(),
                (self ? "Left the workspace: " : "Removed ") + target.getUser().getDisplayName());
    }

    private WorkspaceMember loadMember(UUID workspaceId, UUID memberId) {
        WorkspaceMember m = members.findById(memberId).orElseThrow(() -> ApiException.notFound("Member"));
        if (!m.getWorkspace().getId().equals(workspaceId)) {
            throw ApiException.notFound("Member");
        }
        return m;
    }

    private Workspace load(UUID workspaceId) {
        return workspaces.findById(workspaceId).orElseThrow(() -> ApiException.notFound("Workspace"));
    }

    private WorkspaceDto toDto(Workspace ws, WorkspaceRole role, long memberCount) {
        return new WorkspaceDto(ws.getId(), ws.getName(), ws.getDescription(), UserMapper.toSummary(ws.getOwner()),
                role, memberCount, ws.getCreatedAt(), ws.getUpdatedAt());
    }

    private MemberDto toMemberDto(WorkspaceMember m) {
        return new MemberDto(m.getId(), UserMapper.toSummary(m.getUser()), m.getRole(), m.getCreatedAt());
    }
}
