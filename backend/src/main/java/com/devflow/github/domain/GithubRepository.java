package com.devflow.github.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** A repository the workspace has selected for use in DevFlow (snapshot of its metadata). */
@Getter
@Setter
@Entity
@Table(name = "github_repositories")
public class GithubRepository extends BaseEntity {

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "connection_id", nullable = false)
    private UUID connectionId;

    @Column(name = "github_repo_id", nullable = false)
    private long githubRepoId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(length = 1000)
    private String description;

    @Column(name = "private_repo", nullable = false)
    private boolean privateRepo;

    @Column(name = "default_branch")
    private String defaultBranch;

    @Column(name = "html_url", nullable = false, length = 500)
    private String htmlUrl;

    @Column(length = 100)
    private String language;

    @Column(nullable = false)
    private int stars;
}
