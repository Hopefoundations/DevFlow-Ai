package com.devflow.apiclient.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** Folder inside a collection. Folders can be nested (parentFolderId). */
@Getter
@Setter
@Entity
@Table(name = "api_folders")
public class ApiFolder extends BaseEntity {

    @Column(name = "collection_id", nullable = false)
    private UUID collectionId;

    @Column(name = "parent_folder_id")
    private UUID parentFolderId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private int position;
}
