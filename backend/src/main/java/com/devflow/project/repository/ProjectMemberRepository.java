package com.devflow.project.repository;

import com.devflow.project.domain.ProjectMember;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

    @EntityGraph(attributePaths = {"user"})
    List<ProjectMember> findByProjectIdOrderByCreatedAtAsc(UUID projectId);

    boolean existsByProjectIdAndUserId(UUID projectId, UUID userId);
}
