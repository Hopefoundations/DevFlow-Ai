package com.devflow.ai.service;

import com.devflow.ai.domain.AiProviderConfig;
import com.devflow.ai.domain.AiProviderConfigRepository;
import com.devflow.ai.dto.AiDtos.ConfigDto;
import com.devflow.ai.dto.AiDtos.ConfigRequest;
import com.devflow.ai.dto.AiDtos.ConfigSource;
import com.devflow.ai.dto.AiDtos.StatusDto;
import com.devflow.ai.provider.AnthropicLlmProvider;
import com.devflow.ai.provider.LlmProvider.ProviderSettings;
import com.devflow.ai.provider.LlmProvider.ProviderType;
import com.devflow.apiclient.execution.UrlSafetyValidator;
import com.devflow.common.crypto.EncryptionService;
import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import com.devflow.workspace.domain.WorkspaceMember;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves which AI provider a workspace uses: the workspace's own configuration (set by an
 * admin in Settings) takes precedence, then the server-wide environment configuration, else none.
 */
@Service
public class AiConfigService {

    /** Effective provider settings for a call. */
    public record Effective(ProviderType provider, ProviderSettings settings, ConfigSource source) {
    }

    private final AiProviderConfigRepository configs;
    private final EncryptionService encryption;
    private final WorkspaceAccessService access;
    private final UrlSafetyValidator urlValidator;
    private final DevFlowProperties.Ai env;

    public AiConfigService(AiProviderConfigRepository configs, EncryptionService encryption,
                           WorkspaceAccessService access, UrlSafetyValidator urlValidator, DevFlowProperties properties) {
        this.configs = configs;
        this.encryption = encryption;
        this.access = access;
        this.urlValidator = urlValidator;
        this.env = properties.ai();
    }

    @Transactional(readOnly = true)
    public StatusDto status(UUID workspaceId, UUID userId) {
        WorkspaceMember me = access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        boolean admin = me.getRole().atLeast(WorkspaceRole.ADMIN);
        return effective(workspaceId)
                .map(e -> new StatusDto(true, e.source(), e.provider(), e.settings().model(), admin))
                .orElse(new StatusDto(false, ConfigSource.NONE, null, null, admin));
    }

    @Transactional(readOnly = true)
    public ConfigDto get(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        return configs.findByWorkspaceId(workspaceId).map(AiConfigService::toDto).orElse(null);
    }

    @Transactional
    public ConfigDto save(UUID workspaceId, UUID userId, ConfigRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        AiProviderConfig c = configs.findByWorkspaceId(workspaceId).orElseGet(AiProviderConfig::new);
        boolean isNew = c.getId() == null;
        if (isNew && (request.apiKey() == null || request.apiKey().isBlank())) {
            throw ApiException.badRequest("An API key is required");
        }
        String model = request.model() == null ? "" : request.model().trim();
        String baseUrl = request.baseUrl() == null || request.baseUrl().isBlank() ? null : request.baseUrl().trim();
        if (request.provider() == ProviderType.ANTHROPIC) {
            if (model.isEmpty()) {
                model = AnthropicLlmProvider.DEFAULT_MODEL;
            }
            // Custom Anthropic endpoints are server-level only (env config), never set from the UI.
            baseUrl = null;
        } else {
            if (model.isEmpty()) {
                throw ApiException.badRequest("Model is required for OpenAI-compatible providers (e.g. gpt-4o-mini)");
            }
            if (baseUrl == null) {
                throw ApiException.badRequest("Base URL is required for OpenAI-compatible providers (e.g. https://api.openai.com/v1)");
            }
            if (!baseUrl.toLowerCase(Locale.ROOT).startsWith("https://") && !urlValidator.isAllowPrivate()) {
                throw ApiException.badRequest("Base URL must use https://");
            }
            urlValidator.validate(baseUrl); // SSRF protection
        }
        c.setWorkspaceId(workspaceId);
        c.setProvider(request.provider());
        c.setModel(model);
        c.setBaseUrl(baseUrl);
        if (request.apiKey() != null && !request.apiKey().isBlank()) {
            c.setEncryptedApiKey(encryption.encrypt(request.apiKey().trim()));
        }
        c.setEnabled(request.enabled() == null || request.enabled());
        c.setUpdatedBy(userId);
        configs.save(c);
        return toDto(c);
    }

    @Transactional
    public void delete(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        configs.findByWorkspaceId(workspaceId).ifPresent(configs::delete);
    }

    /** The provider to use for this workspace, if any. Caller must have checked access. */
    @Transactional(readOnly = true)
    public Optional<Effective> effective(UUID workspaceId) {
        Optional<AiProviderConfig> ws = configs.findByWorkspaceId(workspaceId).filter(AiProviderConfig::isEnabled);
        if (ws.isPresent()) {
            AiProviderConfig c = ws.get();
            return Optional.of(new Effective(c.getProvider(), new ProviderSettings(encryption.decrypt(c.getEncryptedApiKey()),
                    c.getModel(), c.getBaseUrl(), env.timeout()), ConfigSource.WORKSPACE));
        }
        if (env.environmentConfigured()) {
            ProviderType type;
            try {
                type = ProviderType.valueOf(env.provider().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            String model = env.model() == null || env.model().isBlank()
                    ? (type == ProviderType.ANTHROPIC ? AnthropicLlmProvider.DEFAULT_MODEL : null) : env.model().trim();
            return Optional.of(new Effective(type, new ProviderSettings(env.apiKey().trim(), model,
                    env.baseUrl() == null || env.baseUrl().isBlank() ? null : env.baseUrl().trim(), env.timeout()),
                    ConfigSource.ENVIRONMENT));
        }
        return Optional.empty();
    }

    private static ConfigDto toDto(AiProviderConfig c) {
        return new ConfigDto(c.getProvider(), c.getModel(), c.getBaseUrl(), c.isEnabled(),
                c.getEncryptedApiKey() != null, c.getUpdatedAt());
    }
}
