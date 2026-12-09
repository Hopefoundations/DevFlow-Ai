package com.devflow.task.service;

import com.devflow.activity.ActivityService;
import com.devflow.auth.domain.User;
import com.devflow.auth.repository.UserRepository;
import com.devflow.auth.service.UserMapper;
import com.devflow.common.error.ApiException;
import com.devflow.project.domain.Project;
import com.devflow.project.service.ProjectService;
import com.devflow.task.domain.Task;
import com.devflow.task.domain.TaskComment;
import com.devflow.task.domain.TaskGithubLink;
import com.devflow.task.dto.TaskDtos.CommentDto;
import com.devflow.task.dto.TaskDtos.CreateCommentRequest;
import com.devflow.task.dto.TaskDtos.CreateTaskRequest;
import com.devflow.task.dto.TaskDtos.GithubLinkDto;
import com.devflow.task.dto.TaskDtos.MoveTaskRequest;
import com.devflow.task.dto.TaskDtos.TaskDto;
import com.devflow.task.dto.TaskDtos.TaskFilter;
import com.devflow.task.dto.TaskDtos.UpdateTaskRequest;
import com.devflow.task.repository.TaskCommentRepository;
import com.devflow.task.repository.TaskGithubLinkRepository;
import com.devflow.task.repository.TaskRepository;
import com.devflow.workspace.domain.WorkspaceMember;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TaskService {

    private static final int MAX_RESULTS = 500;

    private final TaskRepository tasks;
    private final TaskCommentRepository comments;
    private final TaskGithubLinkRepository links;
    private final UserRepository users;
    private final ProjectService projectService;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public TaskService(TaskRepository tasks, TaskCommentRepository comments, TaskGithubLinkRepository links,
                       UserRepository users, ProjectService projectService, WorkspaceAccessService access,
                       ActivityService activity) {
        this.tasks = tasks;
        this.comments = comments;
        this.links = links;
        this.users = users;
        this.projectService = projectService;
        this.access = access;
        this.activity = activity;
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public List<TaskDto> list(UUID workspaceId, UUID userId, TaskFilter filter) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        Specification<Task> spec = (root, query, cb) -> cb.equal(root.get("workspaceId"), workspaceId);
        if (filter.projectId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("project").get("id"), filter.projectId()));
        }
        if (filter.status() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), filter.status()));
        }
        if (filter.priority() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("priority"), filter.priority()));
        }
        if (Boolean.TRUE.equals(filter.unassigned())) {
            spec = spec.and((r, q, cb) -> cb.isNull(r.get("assignee")));
        } else if (filter.assigneeId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("assignee").get("id"), filter.assigneeId()));
        }
        if (filter.q() != null && !filter.q().isBlank()) {
            String like = "%" + escapeLike(filter.q().trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((r, q, cb) -> cb.or(
                    cb.like(cb.lower(r.get("title")), like, '\\'),
                    cb.like(cb.lower(cb.coalesce(r.get("description"), "")), like, '\\')));
        }
        // fetch associations in the same query to avoid N+1 selects
        spec = spec.and((r, q, cb) -> {
            if (q != null && Task.class.equals(q.getResultType())) {
                r.fetch("project", JoinType.INNER);
                r.fetch("assignee", JoinType.LEFT);
                r.fetch("reporter", JoinType.LEFT);
            }
            return cb.conjunction();
        });
        Sort sort = Sort.by("status").ascending().and(Sort.by("position")).and(Sort.by("createdAt"));
        List<Task> found = tasks.findAll(spec, PageRequest.of(0, MAX_RESULTS, sort)).getContent();
        return toDtos(found);
    }

    @Transactional(readOnly = true)
    public TaskDto get(UUID workspaceId, UUID taskId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return toDtos(List.of(load(workspaceId, taskId))).getFirst();
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public TaskDto create(UUID workspaceId, UUID userId, CreateTaskRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Project project = projectService.load(workspaceId, request.projectId());
        Task t = new Task();
        t.setWorkspaceId(workspaceId);
        t.setProject(project);
        t.setTitle(request.title().trim());
        t.setDescription(request.description());
        t.setStatus(request.status() == null ? Task.Status.TODO : request.status());
        t.setPriority(request.priority() == null ? Task.Priority.MEDIUM : request.priority());
        t.setAssignee(resolveAssignee(workspaceId, request.assigneeId()));
        t.setReporter(users.getReferenceById(userId));
        t.setDueDate(request.dueDate());
        t.setPosition(tasks.maxPosition(project.getId(), t.getStatus()) + 1);
        tasks.save(t);
        activity.record(workspaceId, project.getId(), userId, "task.created", "TASK", t.getId(),
                "Created task \"" + t.getTitle() + "\" in " + t.getStatus());
        return toDtos(List.of(t)).getFirst();
    }

    @Transactional
    public TaskDto update(UUID workspaceId, UUID taskId, UUID userId, UpdateTaskRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Task t = load(workspaceId, taskId);
        List<String> changes = new ArrayList<>();
        if (request.title() != null && !request.title().isBlank() && !request.title().trim().equals(t.getTitle())) {
            t.setTitle(request.title().trim());
            changes.add("title");
        }
        if (request.description() != null && !request.description().equals(t.getDescription())) {
            t.setDescription(request.description());
            changes.add("description");
        }
        if (request.priority() != null && request.priority() != t.getPriority()) {
            changes.add("priority " + t.getPriority() + " → " + request.priority());
            t.setPriority(request.priority());
        }
        if (request.status() != null && request.status() != t.getStatus()) {
            changes.add("status " + t.getStatus() + " → " + request.status());
            t.setStatus(request.status());
            t.setPosition(tasks.maxPosition(t.getProject().getId(), request.status()) + 1);
        }
        if (Boolean.TRUE.equals(request.clearAssignee())) {
            if (t.getAssignee() != null) {
                t.setAssignee(null);
                changes.add("unassigned");
            }
        } else if (request.assigneeId() != null
                && (t.getAssignee() == null || !t.getAssignee().getId().equals(request.assigneeId()))) {
            t.setAssignee(resolveAssignee(workspaceId, request.assigneeId()));
            changes.add("assigned to " + t.getAssignee().getDisplayName());
        }
        if (Boolean.TRUE.equals(request.clearDueDate())) {
            t.setDueDate(null);
            changes.add("due date cleared");
        } else if (request.dueDate() != null && !request.dueDate().equals(t.getDueDate())) {
            t.setDueDate(request.dueDate());
            changes.add("due " + request.dueDate());
        }
        if (!changes.isEmpty()) {
            activity.record(workspaceId, t.getProject().getId(), userId, "task.updated", "TASK", t.getId(),
                    "Updated \"" + t.getTitle() + "\": " + String.join(", ", changes));
        }
        return toDtos(List.of(t)).getFirst();
    }

    /**
     * Kanban drag-and-drop: moves the task into {@code status} at index {@code position}
     * and renumbers that column so the order is stable and persisted.
     */
    @Transactional
    public TaskDto move(UUID workspaceId, UUID taskId, UUID userId, MoveTaskRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Task t = load(workspaceId, taskId);
        Task.Status from = t.getStatus();
        List<Task> column = new ArrayList<>(tasks.findByProjectIdAndStatusOrderByPositionAscCreatedAtAsc(
                t.getProject().getId(), request.status()));
        column.removeIf(other -> other.getId().equals(t.getId()));
        int index = Math.min(request.position(), column.size());
        column.add(index, t);
        t.setStatus(request.status());
        for (int i = 0; i < column.size(); i++) {
            column.get(i).setPosition(i);
        }
        if (from != request.status()) {
            activity.record(workspaceId, t.getProject().getId(), userId, "task.moved", "TASK", t.getId(),
                    "Moved \"" + t.getTitle() + "\" from " + from + " to " + request.status());
        }
        return toDtos(List.of(t)).getFirst();
    }

    @Transactional
    public void delete(UUID workspaceId, UUID taskId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Task t = load(workspaceId, taskId);
        activity.record(workspaceId, t.getProject().getId(), userId, "task.deleted", "TASK", t.getId(),
                "Deleted task \"" + t.getTitle() + "\"");
        tasks.delete(t);
    }

    // ------------------------------------------------------------------ comments

    @Transactional(readOnly = true)
    public List<CommentDto> listComments(UUID workspaceId, UUID taskId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        load(workspaceId, taskId);
        return comments.findByTaskIdOrderByCreatedAtAsc(taskId).stream().map(this::toCommentDto).toList();
    }

    @Transactional
    public CommentDto addComment(UUID workspaceId, UUID taskId, UUID userId, CreateCommentRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Task t = load(workspaceId, taskId);
        TaskComment c = new TaskComment();
        c.setTask(t);
        c.setAuthor(users.getReferenceById(userId));
        c.setBody(request.body().trim());
        comments.save(c);
        activity.record(workspaceId, t.getProject().getId(), userId, "task.commented", "TASK", t.getId(),
                "Commented on \"" + t.getTitle() + "\"");
        return toCommentDto(c);
    }

    /** Authors can delete their own comments; workspace admins can delete any comment. */
    @Transactional
    public void deleteComment(UUID workspaceId, UUID taskId, UUID commentId, UUID userId) {
        WorkspaceMember me = access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        load(workspaceId, taskId);
        TaskComment c = comments.findById(commentId)
                .filter(x -> x.getTask().getId().equals(taskId))
                .orElseThrow(() -> ApiException.notFound("Comment"));
        boolean isAuthor = c.getAuthor() != null && c.getAuthor().getId().equals(userId);
        if (!isAuthor && !me.getRole().atLeast(WorkspaceRole.ADMIN)) {
            throw ApiException.forbidden("Only the author or a workspace admin can delete this comment");
        }
        comments.delete(c);
    }

    // ------------------------------------------------------------------ helpers

    /** Loads a task and guarantees it belongs to the workspace. */
    @Transactional(readOnly = true)
    public Task load(UUID workspaceId, UUID taskId) {
        return tasks.findByIdAndWorkspaceId(taskId, workspaceId).orElseThrow(() -> ApiException.notFound("Task"));
    }

    private User resolveAssignee(UUID workspaceId, UUID assigneeId) {
        if (assigneeId == null) {
            return null;
        }
        if (!access.isMember(workspaceId, assigneeId)) {
            throw ApiException.badRequest("Assignee must be a member of this workspace");
        }
        return users.findById(assigneeId).orElseThrow(() -> ApiException.notFound("User"));
    }

    private List<TaskDto> toDtos(List<Task> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Collection<UUID> ids = list.stream().map(Task::getId).toList();
        Map<UUID, Long> commentCounts = new HashMap<>();
        comments.countByTaskIds(ids).forEach(r -> commentCounts.put((UUID) r[0], (Long) r[1]));
        Map<UUID, List<GithubLinkDto>> linkMap = links.findByTaskIdInOrderByCreatedAtAsc(ids).stream()
                .collect(Collectors.groupingBy(l -> l.getTask().getId(),
                        Collectors.mapping(TaskService::toLinkDto, Collectors.toList())));
        return list.stream().map(t -> new TaskDto(t.getId(), t.getProject().getId(), t.getProject().getName(),
                t.getTitle(), t.getDescription(), t.getStatus(), t.getPriority(),
                UserMapper.toSummary(t.getAssignee()), UserMapper.toSummary(t.getReporter()), t.getDueDate(),
                t.getPosition(), commentCounts.getOrDefault(t.getId(), 0L),
                linkMap.getOrDefault(t.getId(), List.of()), t.getCreatedAt(), t.getUpdatedAt())).toList();
    }

    public static GithubLinkDto toLinkDto(TaskGithubLink l) {
        return new GithubLinkDto(l.getId(), l.getRepositoryFullName(), l.getLinkType(), l.getNumber(),
                l.getTitle(), l.getUrl(), l.getState());
    }

    private CommentDto toCommentDto(TaskComment c) {
        return new CommentDto(c.getId(), c.getTask().getId(), UserMapper.toSummary(c.getAuthor()), c.getBody(),
                c.getCreatedAt());
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
