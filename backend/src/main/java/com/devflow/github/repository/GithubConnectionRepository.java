package com.devflow.github.repository;

import com.devflow.github.domain.GithubConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GithubConnectionRepository extends JpaRepository<GithubConnection, UUID> {

    Optional<GithubConnection> findByWorkspaceId(UUID workspaceId);
}
