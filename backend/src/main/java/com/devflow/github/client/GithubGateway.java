package com.devflow.github.client;

import com.devflow.github.client.GithubModels.GhBranch;
import com.devflow.github.client.GithubModels.GhCommit;
import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import com.devflow.github.client.GithubModels.GhRepo;
import com.devflow.github.client.GithubModels.GhUser;

import java.util.List;

/**
 * Read access to GitHub. Two implementations: {@link GithubApiClient} (real REST API) and
 * {@link DemoGithubGateway} (clearly-labelled mock data, development only).
 */
public interface GithubGateway {

    GhUser getUser(String token);

    List<GhRepo> listRepositories(String token);

    GhRepo getRepository(String token, String fullName);

    List<GhBranch> listBranches(String token, String fullName);

    List<GhCommit> listCommits(String token, String fullName, String branch);

    List<GhPull> listPulls(String token, String fullName, String state);

    List<GhIssue> listIssues(String token, String fullName, String state);

    GhPull getPull(String token, String fullName, int number);

    GhIssue getIssue(String token, String fullName, int number);

    /** Raised when GitHub rejects the token (revoked / expired). */
    class InvalidTokenException extends RuntimeException {
        public InvalidTokenException() {
            super("GitHub rejected the access token (it may have been revoked or expired). Reconnect GitHub.");
        }
    }
}
