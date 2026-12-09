package com.devflow.github.dto;

import com.devflow.github.domain.GithubConnection;
import com.devflow.task.domain.TaskGithubLink;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class GithubDtos {

    private GithubDtos() {
    }

    public record ConfigStatusDto(boolean oauthConfigured, boolean demoModeEnabled, String callbackUrl) {
    }

    /** connected=false means the workspace has no GitHub connection yet. Never contains the token. */
    public record ConnectionDto(boolean connected, GithubConnection.Type type, String githubLogin,
                                GithubConnection.Status status, String scopes, String lastError, boolean demo,
                                Instant connectedAt) {
    }

    public record AuthorizeUrlDto(String authorizeUrl) {
    }

    public record ConnectTokenRequest(@NotBlank @Size(max = 300) String token) {
    }

    public record SelectRepositoryRequest(@NotBlank @Size(max = 201) String fullName) {
    }

    public record RepositoryDto(UUID id, long githubRepoId, String fullName, String description, boolean privateRepo,
                                String defaultBranch, String htmlUrl, String language, int stars, Instant addedAt) {
    }

    public record AvailableRepoDto(long githubRepoId, String fullName, String description, boolean privateRepo,
                                   String language, int stars, Instant updatedAt, boolean selected) {
    }

    public record LinkTaskRequest(@NotNull UUID repositoryId, @NotNull TaskGithubLink.LinkType type,
                                  @NotNull @Min(1) Integer number) {
    }
}
