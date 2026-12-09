package com.devflow.workspace.domain;

/**
 * Permission level inside a workspace, from least to most privileged.
 * <ul>
 *   <li>VIEWER – read-only access</li>
 *   <li>MEMBER – create/edit projects, tasks, API requests; execute requests; use AI</li>
 *   <li>ADMIN  – manage members, webhooks, GitHub connection, AI configuration</li>
 *   <li>OWNER  – everything, including deleting the workspace (exactly one per workspace)</li>
 * </ul>
 */
public enum WorkspaceRole {
    VIEWER, MEMBER, ADMIN, OWNER;

    public boolean atLeast(WorkspaceRole required) {
        return this.ordinal() >= required.ordinal();
    }
}
