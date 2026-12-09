package com.devflow.task.web;

import com.devflow.common.security.CurrentUser;
import com.devflow.task.domain.Task;
import com.devflow.task.dto.TaskDtos.CommentDto;
import com.devflow.task.dto.TaskDtos.CreateCommentRequest;
import com.devflow.task.dto.TaskDtos.CreateTaskRequest;
import com.devflow.task.dto.TaskDtos.MoveTaskRequest;
import com.devflow.task.dto.TaskDtos.TaskDto;
import com.devflow.task.dto.TaskDtos.TaskFilter;
import com.devflow.task.dto.TaskDtos.UpdateTaskRequest;
import com.devflow.task.service.TaskService;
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
@RequestMapping("/api/workspaces/{workspaceId}/tasks")
public class TaskController {

    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    @GetMapping
    public List<TaskDto> list(@PathVariable UUID workspaceId,
                              @RequestParam(required = false) UUID projectId,
                              @RequestParam(required = false) Task.Status status,
                              @RequestParam(required = false) Task.Priority priority,
                              @RequestParam(required = false) UUID assigneeId,
                              @RequestParam(required = false) Boolean unassigned,
                              @RequestParam(required = false) String q) {
        return service.list(workspaceId, CurrentUser.id(),
                new TaskFilter(projectId, status, priority, assigneeId, unassigned, q));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TaskDto create(@PathVariable UUID workspaceId, @Valid @RequestBody CreateTaskRequest request) {
        return service.create(workspaceId, CurrentUser.id(), request);
    }

    @GetMapping("/{taskId}")
    public TaskDto get(@PathVariable UUID workspaceId, @PathVariable UUID taskId) {
        return service.get(workspaceId, taskId, CurrentUser.id());
    }

    @PatchMapping("/{taskId}")
    public TaskDto update(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                          @Valid @RequestBody UpdateTaskRequest request) {
        return service.update(workspaceId, taskId, CurrentUser.id(), request);
    }

    @PatchMapping("/{taskId}/move")
    public TaskDto move(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                        @Valid @RequestBody MoveTaskRequest request) {
        return service.move(workspaceId, taskId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{taskId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId, @PathVariable UUID taskId) {
        service.delete(workspaceId, taskId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{taskId}/comments")
    public List<CommentDto> comments(@PathVariable UUID workspaceId, @PathVariable UUID taskId) {
        return service.listComments(workspaceId, taskId, CurrentUser.id());
    }

    @PostMapping("/{taskId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentDto addComment(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                                 @Valid @RequestBody CreateCommentRequest request) {
        return service.addComment(workspaceId, taskId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{taskId}/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                                              @PathVariable UUID commentId) {
        service.deleteComment(workspaceId, taskId, commentId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }
}
