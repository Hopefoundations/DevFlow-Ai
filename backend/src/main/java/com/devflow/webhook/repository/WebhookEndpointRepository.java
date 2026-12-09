package com.devflow.webhook.repository;

import com.devflow.webhook.domain.WebhookEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    Optional<WebhookEndpoint> findByPublicId(String publicId);

    Optional<WebhookEndpoint> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<WebhookEndpoint> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

    boolean existsByWorkspaceIdAndNameIgnoreCase(UUID workspaceId, String name);

    @Modifying
    @Transactional
    @Query("update WebhookEndpoint e set e.lastReceivedAt = :now where e.id = :id")
    int touchLastReceived(@Param("id") UUID id, @Param("now") Instant now);
}
