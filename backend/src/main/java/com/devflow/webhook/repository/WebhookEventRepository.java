package com.devflow.webhook.repository;

import com.devflow.webhook.domain.WebhookEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID>, JpaSpecificationExecutor<WebhookEvent> {

    Optional<WebhookEvent> findByEndpointIdAndIdempotencyKey(UUID endpointId, String idempotencyKey);

    Optional<WebhookEvent> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<WebhookEvent> findByWorkspaceIdOrderByReceivedAtDesc(UUID workspaceId, Pageable pageable);

    @Query("select e.id from WebhookEvent e where e.status = com.devflow.webhook.domain.WebhookEvent.Status.FAILED "
            + "and e.nextRetryAt is not null and e.nextRetryAt <= :now order by e.nextRetryAt")
    List<UUID> findDueForRetry(@Param("now") Instant now, Pageable pageable);

    @Modifying
    @Transactional
    @Query("update WebhookEvent e set e.duplicateCount = e.duplicateCount + 1, e.updatedAt = :now where e.id = :id")
    int incrementDuplicate(@Param("id") UUID id, @Param("now") Instant now);

    /** [endpointId, status, count] */
    @Query("select e.endpointId, e.status, count(e) from WebhookEvent e where e.workspaceId = :ws group by e.endpointId, e.status")
    List<Object[]> countByEndpointAndStatus(@Param("ws") UUID workspaceId);

    long countByWorkspaceId(UUID workspaceId);
}
