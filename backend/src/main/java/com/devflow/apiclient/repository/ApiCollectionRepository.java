package com.devflow.apiclient.repository;

import com.devflow.apiclient.domain.ApiCollection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiCollectionRepository extends JpaRepository<ApiCollection, UUID> {

    List<ApiCollection> findByWorkspaceIdOrderByNameAsc(UUID workspaceId);

    Optional<ApiCollection> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndNameIgnoreCase(UUID workspaceId, String name);
}
