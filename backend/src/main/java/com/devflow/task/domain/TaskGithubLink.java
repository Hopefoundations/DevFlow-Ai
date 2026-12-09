package com.devflow.task.domain;

import com.devflow.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** Link between a task and a GitHub issue or pull request (snapshot of title/state at link time). */
@Getter
@Setter
@Entity
@Table(name = "task_github_links")
public class TaskGithubLink extends BaseEntity {

    public enum LinkType { ISSUE, PULL_REQUEST }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @Column(name = "repository_id")
    private UUID repositoryId;

    @Column(name = "repository_full_name", nullable = false)
    private String repositoryFullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "link_type", nullable = false, length = 20)
    private LinkType linkType;

    @Column(nullable = false)
    private int number;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(nullable = false, length = 500)
    private String url;

    @Column(length = 20)
    private String state;
}
