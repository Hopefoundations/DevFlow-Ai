package com.devflow.github.client;

import java.time.Instant;

/** Plain data returned by a {@link GithubGateway}, independent of GitHub's JSON shape. */
public final class GithubModels {

    private GithubModels() {
    }

    public record GhUser(long id, String login, String name, String avatarUrl, String scopes) {
    }

    public record GhRepo(long id, String fullName, String description, boolean privateRepo, String defaultBranch,
                         String htmlUrl, String language, int stars, Instant updatedAt) {
    }

    public record GhBranch(String name, String sha, boolean protectedBranch) {
    }

    public record GhCommit(String sha, String message, String authorName, String authorLogin, Instant date,
                           String htmlUrl) {
    }

    public record GhPull(int number, String title, String state, String author, boolean draft, String htmlUrl,
                         String headRef, String baseRef, Instant createdAt, Instant updatedAt) {
    }

    public record GhIssue(int number, String title, String state, String author, String htmlUrl, Instant createdAt) {
    }
}
