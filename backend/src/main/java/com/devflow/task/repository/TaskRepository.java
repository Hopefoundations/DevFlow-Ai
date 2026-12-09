package com.devflow.task.repository;

import com.devflow.task.domain.Task;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID>, JpaSpecificationExecutor<Task> {

    @EntityGraph(attributePaths = {"project", "assignee", "reporter"})
    Optional<Task> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Task> findByProjectIdAndStatusOrderByPositionAscCreatedAtAsc(UUID projectId, Task.Status status);

    @Query("select coalesce(max(t.position), -1) from Task t where t.project.id = :projectId and t.status = :status")
    int maxPosition(@Param("projectId") UUID projectId, @Param("status") Task.Status status);

    @Query("select t.status, count(t) from Task t where t.workspaceId = :workspaceId group by t.status")
    List<Object[]> countByStatus(@Param("workspaceId") UUID workspaceId);

    @Query("select count(t) from Task t where t.workspaceId = :workspaceId and t.status <> com.devflow.task.domain.Task.Status.DONE"
            + " and t.dueDate is not null and t.dueDate < :today")
    long countOverdue(@Param("workspaceId") UUID workspaceId, @Param("today") java.time.LocalDate today);

    @Query("select count(t) from Task t where t.workspaceId = :workspaceId and t.assignee.id = :userId"
            + " and t.status <> com.devflow.task.domain.Task.Status.DONE")
    long countOpenAssignedTo(@Param("workspaceId") UUID workspaceId, @Param("userId") UUID userId);
}
