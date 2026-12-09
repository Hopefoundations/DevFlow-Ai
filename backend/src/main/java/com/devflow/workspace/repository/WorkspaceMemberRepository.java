package com.devflow.workspace.repository;

import com.devflow.workspace.domain.WorkspaceMember;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, UUID> {

    Optional<WorkspaceMember> findByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

    boolean existsByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

    @EntityGraph(attributePaths = {"workspace", "workspace.owner"})
    List<WorkspaceMember> findByUserIdOrderByCreatedAtAsc(UUID userId);

    @EntityGraph(attributePaths = {"user"})
    List<WorkspaceMember> findByWorkspaceIdOrderByCreatedAtAsc(UUID workspaceId);

    long countByWorkspaceId(UUID workspaceId);

    @Query("select m.workspace.id, count(m) from WorkspaceMember m where m.workspace.id in :ids group by m.workspace.id")
    List<Object[]> countByWorkspaceIds(@Param("ids") List<UUID> ids);
}
