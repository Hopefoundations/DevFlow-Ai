package com.devflow.monitoring;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiExecutionLogRepository extends JpaRepository<ApiExecutionLog, UUID>,
        JpaSpecificationExecutor<ApiExecutionLog> {

    Optional<ApiExecutionLog> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<ApiExecutionLog> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId, Pageable pageable);

    long countByWorkspaceId(UUID workspaceId);

    long countByWorkspaceIdAndSuccess(UUID workspaceId, boolean success);

    /** [total, successes, avg duration, p95 duration] */
    @Query(value = """
            select count(*), coalesce(sum(case when success then 1 else 0 end), 0),
                   coalesce(avg(duration_ms), 0),
                   coalesce(percentile_cont(0.95) within group (order by duration_ms), 0)
            from api_execution_logs where workspace_id = :ws and created_at >= :since
            """, nativeQuery = true)
    List<Object[]> summary(@Param("ws") UUID workspaceId, @Param("since") Instant since);

    /** [day, total, successes, avg duration] per UTC day */
    @Query(value = """
            select to_char(date_trunc('day', created_at at time zone 'UTC'), 'YYYY-MM-DD') as day,
                   count(*), sum(case when success then 1 else 0 end), avg(duration_ms)
            from api_execution_logs where workspace_id = :ws and created_at >= :since
            group by 1 order by 1
            """, nativeQuery = true)
    List<Object[]> daily(@Param("ws") UUID workspaceId, @Param("since") Instant since);

    /** [status code (0 = no response), count] */
    @Query(value = """
            select status_code, count(*) from api_execution_logs
            where workspace_id = :ws and created_at >= :since and status_code is not null
            group by 1 order by 2 desc
            """, nativeQuery = true)
    List<Object[]> statusDistribution(@Param("ws") UUID workspaceId, @Param("since") Instant since);

    /** [method, host, path, total, failures, avg duration] */
    @Query(value = """
            select method, host, path, count(*), sum(case when success then 0 else 1 end), avg(duration_ms)
            from api_execution_logs where workspace_id = :ws and created_at >= :since
            group by method, host, path order by count(*) desc limit 10
            """, nativeQuery = true)
    List<Object[]> topEndpoints(@Param("ws") UUID workspaceId, @Param("since") Instant since);
}
