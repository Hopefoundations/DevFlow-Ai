package com.devflow.apiclient.repository;

import com.devflow.apiclient.domain.ApiRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiRequestRepository extends JpaRepository<ApiRequest, UUID> {

    List<ApiRequest> findByCollectionIdOrderByPositionAscNameAsc(UUID collectionId);

    Optional<ApiRequest> findByIdAndCollectionId(UUID id, UUID collectionId);

    long countByCollectionId(UUID collectionId);

    @Query("select coalesce(max(r.position), -1) from ApiRequest r where r.collectionId = :collectionId")
    int maxPosition(@Param("collectionId") UUID collectionId);

    /** Finds a request only if its collection belongs to the given workspace. */
    @Query("select r from ApiRequest r where r.id = :id and r.collectionId in "
            + "(select c.id from ApiCollection c where c.workspaceId = :workspaceId)")
    Optional<ApiRequest> findInWorkspace(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    @Query("select r.collectionId, count(r) from ApiRequest r where r.collectionId in :ids group by r.collectionId")
    List<Object[]> countByCollectionIds(@Param("ids") List<UUID> ids);
}
