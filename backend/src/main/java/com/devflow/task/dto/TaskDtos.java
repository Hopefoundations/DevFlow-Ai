package com.devflow.task.dto;

import com.devflow.auth.dto.AuthDtos.UserSummary;
import com.devflow.task.domain.Task;
import com.devflow.task.domain.TaskGithubLink;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class TaskDtos {

    private TaskDtos() {
    }

    public record CreateTaskRequest(
            @NotNull UUID projectId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 20000) String description,
            Task.Status status,
            Task.Priority priority,
            UUID assigneeId,
            LocalDate dueDate) {
    }

    /** Partial update: null fields are left unchanged. Use clearAssignee / clearDueDate to unset. */
    public record UpdateTaskRequest(
            @Size(min = 1, max = 200) String title,
            @Size(max = 20000) String description,
            Task.Status status,
            Task.Priority priority,
            UUID assigneeId,
            Boolean clearAssignee,
            LocalDate dueDate,
            Boolean clearDueDate) {
    }

    public record MoveTaskRequest(@NotNull Task.Status status, @NotNull @Min(0) Integer position) {
    }

    public record GithubLinkDto(UUID id, String repositoryFullName, TaskGithubLink.LinkType linkType, int number,
                                String title, String url, String state) {
    }

    public record TaskDto(UUID id, UUID projectId, String projectName, String title, String description,
                          Task.Status status, Task.Priority priority, UserSummary assignee, UserSummary reporter,
                          LocalDate dueDate, int position, long commentCount, List<GithubLinkDto> githubLinks,
                          Instant createdAt, Instant updatedAt) {
    }

    public record CreateCommentRequest(@NotBlank @Size(max = 10000) String body) {
    }

    public record CommentDto(UUID id, UUID taskId, UserSummary author, String body, Instant createdAt) {
    }

    public record TaskFilter(UUID projectId, Task.Status status, Task.Priority priority, UUID assigneeId,
                             Boolean unassigned, String q) {
    }
}
