package com.devflow.apiclient.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Named set of variables (e.g. "Staging": baseUrl, apiKey) substituted into requests as {{name}}.
 * Values of secret variables are stored AES-GCM encrypted.
 */
@Getter
@Setter
@Entity
@Table(name = "api_environments")
public class ApiEnvironment extends BaseEntity {

    public record Variable(String key, String value, boolean enabled, boolean secret) {
    }

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 120)
    private String name;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<Variable> variables = new ArrayList<>();
}
