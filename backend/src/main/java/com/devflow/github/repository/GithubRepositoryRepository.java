package com.devflow.github.repository;

import com.devflow.github.domain.GithubRepository;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GithubRepositoryRepository extends JpaRepository<GithubRepository, UUID> {

    List<GithubRepository> findByWorkspaceIdOrderByFullNameAsc(UUID workspaceId);

    Optional<GithubRepository> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndGithubRepoId(UUID workspaceId, long githubRepoId);
}
