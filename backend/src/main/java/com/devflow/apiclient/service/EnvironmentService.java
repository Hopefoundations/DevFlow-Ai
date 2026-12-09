package com.devflow.apiclient.service;

import com.devflow.apiclient.domain.ApiEnvironment;
import com.devflow.apiclient.domain.ApiEnvironment.Variable;
import com.devflow.apiclient.dto.ApiDtos.EnvironmentDto;
import com.devflow.apiclient.dto.ApiDtos.EnvironmentRequest;
import com.devflow.apiclient.dto.ApiDtos.VariableDto;
import com.devflow.apiclient.dto.ApiDtos.VariableInput;
import com.devflow.apiclient.repository.ApiEnvironmentRepository;
import com.devflow.common.crypto.EncryptionService;
import com.devflow.common.error.ApiException;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Environment variables for the API Workspace. Secret variables are encrypted at rest and never
 * returned to the browser; they are only decrypted in memory when a request is executed.
 */
@Service
public class EnvironmentService {

    private final ApiEnvironmentRepository environments;
    private final WorkspaceAccessService access;
    private final EncryptionService encryption;

    public EnvironmentService(ApiEnvironmentRepository environments, WorkspaceAccessService access,
                              EncryptionService encryption) {
        this.environments = environments;
        this.access = access;
        this.encryption = encryption;
    }

    @Transactional(readOnly = true)
    public List<EnvironmentDto> list(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return environments.findByWorkspaceIdOrderByNameAsc(workspaceId).stream().map(this::toDto).toList();
    }

    @Transactional
    public EnvironmentDto create(UUID workspaceId, UUID userId, EnvironmentRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        String name = request.name().trim();
        if (environments.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
            throw ApiException.conflict("An environment with this name already exists");
        }
        ApiEnvironment env = new ApiEnvironment();
        env.setWorkspaceId(workspaceId);
        env.setName(name);
        env.setVariables(merge(List.of(), request.variables()));
        environments.save(env);
        return toDto(env);
    }

    @Transactional
    public EnvironmentDto update(UUID workspaceId, UUID environmentId, UUID userId, EnvironmentRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        ApiEnvironment env = load(workspaceId, environmentId);
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(env.getName()) && environments.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
            throw ApiException.conflict("An environment with this name already exists");
        }
        env.setName(name);
        env.setVariables(merge(env.getVariables(), request.variables()));
        return toDto(env);
    }

    @Transactional
    public void delete(UUID workspaceId, UUID environmentId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        environments.delete(load(workspaceId, environmentId));
    }

    /** Enabled variables, decrypted, for request execution. Caller must have checked access. */
    @Transactional(readOnly = true)
    public Map<String, String> resolveVariables(UUID workspaceId, UUID environmentId) {
        Map<String, String> vars = new HashMap<>();
        for (Variable v : load(workspaceId, environmentId).getVariables()) {
            if (v.enabled() && v.value() != null) {
                vars.put(v.key(), v.secret() ? encryption.decrypt(v.value()) : v.value());
            }
        }
        return vars;
    }

    /** Names of secret variables, so their values can be redacted from logs. */
    @Transactional(readOnly = true)
    public Set<String> secretNames(UUID workspaceId, UUID environmentId) {
        Set<String> names = new HashSet<>();
        load(workspaceId, environmentId).getVariables().stream().filter(Variable::secret).forEach(v -> names.add(v.key()));
        return names;
    }

    /**
     * Builds the new variable list. A secret variable sent with a null value keeps its previously
     * stored (encrypted) value, so the UI never needs to know the secret to edit other fields.
     */
    private List<Variable> merge(List<Variable> existing, List<VariableInput> inputs) {
        Map<String, Variable> previous = new HashMap<>();
        existing.forEach(v -> previous.put(v.key(), v));
        List<Variable> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (inputs == null) {
            return result;
        }
        for (VariableInput in : inputs) {
            String key = in.key().trim();
            if (!key.matches("[A-Za-z0-9_.\\-]{1,100}")) {
                throw ApiException.badRequest("Variable names may only contain letters, digits, '_', '-' and '.': " + key);
            }
            if (!seen.add(key)) {
                throw ApiException.badRequest("Duplicate variable name: " + key);
            }
            boolean secret = Boolean.TRUE.equals(in.secret());
            boolean enabled = in.enabled() == null || in.enabled();
            String stored;
            if (secret) {
                Variable prev = previous.get(key);
                if (in.value() == null && prev != null && prev.secret()) {
                    stored = prev.value(); // keep existing encrypted value
                } else if (in.value() == null && prev != null) {
                    stored = encryption.encrypt(prev.value()); // turned into a secret
                } else {
                    stored = encryption.encrypt(in.value() == null ? "" : in.value());
                }
            } else {
                stored = in.value() == null ? "" : in.value();
            }
            result.add(new Variable(key, stored, enabled, secret));
        }
        return result;
    }

    private ApiEnvironment load(UUID workspaceId, UUID environmentId) {
        return environments.findByIdAndWorkspaceId(environmentId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Environment"));
    }

    private EnvironmentDto toDto(ApiEnvironment env) {
        List<VariableDto> vars = env.getVariables().stream()
                .map(v -> new VariableDto(v.key(), v.secret() ? null : v.value(), v.enabled(), v.secret(),
                        v.value() != null && !v.value().isEmpty()))
                .toList();
        return new EnvironmentDto(env.getId(), env.getName(), vars, env.getUpdatedAt());
    }
}
