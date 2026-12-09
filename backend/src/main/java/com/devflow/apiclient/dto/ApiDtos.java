package com.devflow.apiclient.dto;

import com.devflow.apiclient.domain.ApiRequest;
import com.devflow.common.web.KeyValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ApiDtos {

    private ApiDtos() {
    }

    // ---------------- collections ----------------

    public record CollectionRequest(@NotBlank @Size(max = 120) String name, @Size(max = 2000) String description) {
    }

    public record CollectionDto(UUID id, String name, String description, long requestCount,
                                Instant createdAt, Instant updatedAt) {
    }

    public record FolderDto(UUID id, UUID parentFolderId, String name, int position) {
    }

    public record CollectionTreeDto(UUID id, String name, String description, List<FolderDto> folders,
                                    List<RequestDto> requests) {
    }

    public record CreateFolderRequest(@NotBlank @Size(max = 120) String name, UUID parentFolderId) {
    }

    public record UpdateFolderRequest(@Size(min = 1, max = 120) String name, UUID parentFolderId, Boolean moveToRoot) {
    }

    // ---------------- requests ----------------

    public record SaveRequestRequest(
            @NotBlank @Size(max = 160) String name,
            @NotNull ApiRequest.Method method,
            @NotBlank @Size(max = 4000) String url,
            @Valid @Size(max = 100) List<KeyValue> headers,
            @Valid @Size(max = 100) List<KeyValue> queryParams,
            @Size(max = 1_048_576) String body,
            ApiRequest.BodyType bodyType,
            @Size(max = 2000) String description,
            UUID folderId) {
    }

    public record RequestDto(UUID id, UUID collectionId, UUID folderId, String name, ApiRequest.Method method,
                             String url, List<KeyValue> headers, List<KeyValue> queryParams, String body,
                             ApiRequest.BodyType bodyType, String description, int position,
                             Instant createdAt, Instant updatedAt) {
    }

    // ---------------- environments ----------------

    public record VariableInput(@NotBlank @Size(max = 100) String key, @Size(max = 8192) String value,
                                Boolean enabled, Boolean secret) {
    }

    public record EnvironmentRequest(@NotBlank @Size(max = 120) String name,
                                     @Valid @Size(max = 200) List<VariableInput> variables) {
    }

    /** Secret variable values are never returned; hasValue tells the UI one is stored. */
    public record VariableDto(String key, String value, boolean enabled, boolean secret, boolean hasValue) {
    }

    public record EnvironmentDto(UUID id, String name, List<VariableDto> variables, Instant updatedAt) {
    }

    // ---------------- execution ----------------

    public record ExecuteRequest(
            @NotNull ApiRequest.Method method,
            @NotBlank @Size(max = 4000) String url,
            @Valid @Size(max = 100) List<KeyValue> headers,
            @Valid @Size(max = 100) List<KeyValue> queryParams,
            String body,
            ApiRequest.BodyType bodyType,
            UUID environmentId,
            UUID requestId,
            @Min(100) @Max(120_000) Integer timeoutMs) {
    }

    public record ExecutionResultDto(UUID logId, Integer statusCode, String statusText, boolean success,
                                     long durationMs, long sizeBytes, List<KeyValue> headers, String body,
                                     boolean bodyIsBinary, boolean truncated, String contentType,
                                     String errorMessage, String finalUrl, List<String> unresolvedVariables,
                                     Instant executedAt) {
    }
}
