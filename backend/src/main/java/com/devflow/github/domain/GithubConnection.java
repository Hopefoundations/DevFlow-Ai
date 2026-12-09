package com.devflow.github.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** A workspace's GitHub connection. The access token is stored AES-GCM encrypted, never in plaintext. */
@Getter
@Setter
@Entity
@Table(name = "github_connections")
public class GithubConnection extends BaseEntity {

    public enum Type { OAUTH, PERSONAL_TOKEN, DEMO }

    public enum Status { ACTIVE, ERROR }

    @Column(name = "workspace_id", nullable = false, unique = true)
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_type", nullable = false, length = 20)
    private Type type;

    @Column(name = "github_login", nullable = false, length = 100)
    private String githubLogin;

    @Column(name = "github_user_id")
    private Long githubUserId;

    @Column(name = "encrypted_access_token", columnDefinition = "text")
    private String encryptedAccessToken;

    @Column(length = 500)
    private String scopes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "connected_by")
    private UUID connectedBy;
}
