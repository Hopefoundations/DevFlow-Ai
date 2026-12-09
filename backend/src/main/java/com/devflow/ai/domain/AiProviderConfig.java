package com.devflow.ai.domain;

import com.devflow.ai.provider.LlmProvider.ProviderType;
import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** Workspace-level AI provider settings. The API key is encrypted and never sent back to clients. */
@Getter
@Setter
@Entity
@Table(name = "ai_provider_configs")
public class AiProviderConfig extends BaseEntity {

    @Column(name = "workspace_id", nullable = false, unique = true)
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ProviderType provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "base_url", length = 500)
    private String baseUrl;

    @Column(name = "encrypted_api_key", nullable = false, columnDefinition = "text")
    private String encryptedApiKey;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "updated_by")
    private UUID updatedBy;
}
