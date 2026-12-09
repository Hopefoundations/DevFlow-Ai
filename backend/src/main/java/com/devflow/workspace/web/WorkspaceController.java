package com.devflow.workspace.web;

import com.devflow.activity.ActivityService;
import com.devflow.activity.ActivityService.ActivityDto;
import com.devflow.common.security.CurrentUser;
import com.devflow.common.web.PageResponse;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.dto.WorkspaceDtos.AddMemberRequest;
import com.devflow.workspace.dto.WorkspaceDtos.CreateWorkspaceRequest;
import com.devflow.workspace.dto.WorkspaceDtos.MemberDto;
import com.devflow.workspace.dto.WorkspaceDtos.UpdateMemberRequest;
import com.devflow.workspace.dto.WorkspaceDtos.UpdateWorkspaceRequest;
import com.devflow.workspace.dto.WorkspaceDtos.WorkspaceDto;
import com.devflow.workspace.service.WorkspaceAccessService;
import com.devflow.workspace.service.WorkspaceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/workspaces")
public class WorkspaceController {

    private final WorkspaceService service;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public WorkspaceController(WorkspaceService service, WorkspaceAccessService access, ActivityService activity) {
        this.service = service;
        this.access = access;
        this.activity = activity;
    }

    @GetMapping
    public List<WorkspaceDto> list() {
        return service.listMine(CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WorkspaceDto create(@Valid @RequestBody CreateWorkspaceRequest request) {
        return service.create(CurrentUser.id(), request);
    }

    @GetMapping("/{workspaceId}")
    public WorkspaceDto get(@PathVariable UUID workspaceId) {
        return service.get(workspaceId, CurrentUser.id());
    }

    @PatchMapping("/{workspaceId}")
    public WorkspaceDto update(@PathVariable UUID workspaceId, @Valid @RequestBody UpdateWorkspaceRequest request) {
        return service.update(workspaceId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{workspaceId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId) {
        service.delete(workspaceId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{workspaceId}/members")
    public List<MemberDto> members(@PathVariable UUID workspaceId) {
        return service.listMembers(workspaceId, CurrentUser.id());
    }

    @PostMapping("/{workspaceId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberDto addMember(@PathVariable UUID workspaceId, @Valid @RequestBody AddMemberRequest request) {
        return service.addMember(workspaceId, CurrentUser.id(), request);
    }

    @PatchMapping("/{workspaceId}/members/{memberId}")
    public MemberDto updateMember(@PathVariable UUID workspaceId, @PathVariable UUID memberId,
                                  @Valid @RequestBody UpdateMemberRequest request) {
        return service.updateMember(workspaceId, memberId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{workspaceId}/members/{memberId}")
    public ResponseEntity<Void> removeMember(@PathVariable UUID workspaceId, @PathVariable UUID memberId) {
        service.removeMember(workspaceId, memberId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{workspaceId}/activity")
    public PageResponse<ActivityDto> activity(@PathVariable UUID workspaceId,
                                              @RequestParam(required = false) UUID projectId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        access.require(workspaceId, CurrentUser.id(), WorkspaceRole.VIEWER);
        return activity.list(workspaceId, projectId, page, size);
    }
}
