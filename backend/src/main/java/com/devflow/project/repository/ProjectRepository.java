package com.devflow.project.repository;

import com.devflow.project.domain.Project;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    @EntityGraph(attributePaths = {"createdBy"})
    List<Project> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

    @EntityGraph(attributePaths = {"createdBy"})
    Optional<Project> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndNameIgnoreCase(UUID workspaceId, String name);

    long countByWorkspaceId(UUID workspaceId);

    /** Rows of [project_id, status, count] — native so the project module doesn't depend on task classes. */
    @Query(value = "select cast(t.project_id as varchar), t.status, count(*) from tasks t "
            + "where t.workspace_id = :workspaceId group by t.project_id, t.status", nativeQuery = true)
    List<Object[]> countTasksByProjectAndStatus(@Param("workspaceId") UUID workspaceId);
}
