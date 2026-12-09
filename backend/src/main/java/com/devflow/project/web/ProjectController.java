package com.devflow.project.web;

import com.devflow.activity.ActivityService;
import com.devflow.activity.ActivityService.ActivityDto;
import com.devflow.common.security.CurrentUser;
import com.devflow.common.web.PageResponse;
import com.devflow.project.dto.ProjectDtos.AddProjectMemberRequest;
import com.devflow.project.dto.ProjectDtos.CreateProjectRequest;
import com.devflow.project.dto.ProjectDtos.ProjectDto;
import com.devflow.project.dto.ProjectDtos.ProjectMemberDto;
import com.devflow.project.dto.ProjectDtos.UpdateProjectRequest;
import com.devflow.project.service.ProjectService;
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
@RequestMapping("/api/workspaces/{workspaceId}/projects")
public class ProjectController {

    private final ProjectService service;
    private final ActivityService activity;

    public ProjectController(ProjectService service, ActivityService activity) {
        this.service = service;
        this.activity = activity;
    }

    @GetMapping
    public List<ProjectDto> list(@PathVariable UUID workspaceId) {
        return service.list(workspaceId, CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectDto create(@PathVariable UUID workspaceId, @Valid @RequestBody CreateProjectRequest request) {
        return service.create(workspaceId, CurrentUser.id(), request);
    }

    @GetMapping("/{projectId}")
    public ProjectDto get(@PathVariable UUID workspaceId, @PathVariable UUID projectId) {
        return service.get(workspaceId, projectId, CurrentUser.id());
    }

    @PatchMapping("/{projectId}")
    public ProjectDto update(@PathVariable UUID workspaceId, @PathVariable UUID projectId,
                             @Valid @RequestBody UpdateProjectRequest request) {
        return service.update(workspaceId, projectId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{projectId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId, @PathVariable UUID projectId) {
        service.delete(workspaceId, projectId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{projectId}/members")
    public List<ProjectMemberDto> members(@PathVariable UUID workspaceId, @PathVariable UUID projectId) {
        return service.listMembers(workspaceId, projectId, CurrentUser.id());
    }

    @PostMapping("/{projectId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectMemberDto addMember(@PathVariable UUID workspaceId, @PathVariable UUID projectId,
                                      @Valid @RequestBody AddProjectMemberRequest request) {
        return service.addMember(workspaceId, projectId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{projectId}/members/{memberId}")
    public ResponseEntity<Void> removeMember(@PathVariable UUID workspaceId, @PathVariable UUID projectId,
                                             @PathVariable UUID memberId) {
        service.removeMember(workspaceId, projectId, memberId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{projectId}/activity")
    public PageResponse<ActivityDto> activity(@PathVariable UUID workspaceId, @PathVariable UUID projectId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        service.get(workspaceId, projectId, CurrentUser.id()); // access + existence check
        return activity.list(workspaceId, projectId, page, size);
    }
}
