package com.devflow.apiclient.domain;

import com.devflow.common.persistence.BaseEntity;
import com.devflow.common.web.KeyValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A saved HTTP request inside a collection. */
@Getter
@Setter
@Entity
@Table(name = "api_requests")
public class ApiRequest extends BaseEntity {

    public enum Method { GET, POST, PUT, PATCH, DELETE }

    public enum BodyType { NONE, JSON, TEXT }

    @Column(name = "collection_id", nullable = false)
    private UUID collectionId;

    @Column(name = "folder_id")
    private UUID folderId;

    @Column(nullable = false, length = 160)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Method method = Method.GET;

    @Column(nullable = false, length = 4000)
    private String url;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<KeyValue> headers = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "query_params", nullable = false, columnDefinition = "jsonb")
    private List<KeyValue> queryParams = new ArrayList<>();

    @Column(columnDefinition = "text")
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "body_type", nullable = false, length = 10)
    private BodyType bodyType = BodyType.NONE;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false)
    private int position;
}
