package com.devflow.apiclient.repository;

import com.devflow.apiclient.domain.ApiFolder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiFolderRepository extends JpaRepository<ApiFolder, UUID> {

    List<ApiFolder> findByCollectionIdOrderByPositionAscNameAsc(UUID collectionId);

    Optional<ApiFolder> findByIdAndCollectionId(UUID id, UUID collectionId);
}
