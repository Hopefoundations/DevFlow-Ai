package com.devflow.apiclient.repository;

import com.devflow.apiclient.domain.ApiEnvironment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiEnvironmentRepository extends JpaRepository<ApiEnvironment, UUID> {

    List<ApiEnvironment> findByWorkspaceIdOrderByNameAsc(UUID workspaceId);

    Optional<ApiEnvironment> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndNameIgnoreCase(UUID workspaceId, String name);
}
