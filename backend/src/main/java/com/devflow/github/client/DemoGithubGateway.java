package com.devflow.github.client;

import com.devflow.common.error.ApiException;
import com.devflow.github.client.GithubModels.GhBranch;
import com.devflow.github.client.GithubModels.GhCommit;
import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import com.devflow.github.client.GithubModels.GhRepo;
import com.devflow.github.client.GithubModels.GhUser;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

/**
 * DEVELOPMENT-ONLY mock GitHub data, used when a workspace creates a DEMO connection (allowed only
 * when DEVFLOW_GITHUB_DEMO_MODE=true). The UI labels all of it as demo data; nothing here talks to GitHub.
 */
@Component
public class DemoGithubGateway implements GithubGateway {

    public static final String DEMO_LOGIN = "devflow-demo";
    private static final Instant T0 = Instant.parse("2026-11-01T10:00:00Z");

    private static final List<GhRepo> REPOS = List.of(
            new GhRepo(900001, "devflow-demo/payments-api", "[DEMO DATA] Example payments service", false, "main",
                    "https://github.com/devflow-demo/payments-api", "Java", 128, T0.plus(5, ChronoUnit.DAYS)),
            new GhRepo(900002, "devflow-demo/web-dashboard", "[DEMO DATA] Example React dashboard", false, "main",
                    "https://github.com/devflow-demo/web-dashboard", "TypeScript", 54, T0.plus(3, ChronoUnit.DAYS)),
            new GhRepo(900003, "devflow-demo/infra", "[DEMO DATA] Example infrastructure-as-code", true, "main",
                    "https://github.com/devflow-demo/infra", "HCL", 7, T0.plus(1, ChronoUnit.DAYS)));

    @Override
    public GhUser getUser(String token) {
        return new GhUser(0, DEMO_LOGIN, "DevFlow Demo (mock data)", null, "repo, read:user (demo)");
    }

    @Override
    public List<GhRepo> listRepositories(String token) {
        return REPOS;
    }

    @Override
    public GhRepo getRepository(String token, String fullName) {
        return REPOS.stream().filter(r -> r.fullName().equalsIgnoreCase(fullName)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Demo repository"));
    }

    @Override
    public List<GhBranch> listBranches(String token, String fullName) {
        getRepository(token, fullName);
        return List.of(new GhBranch("main", "a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0", true),
                new GhBranch("feature/idempotency-keys", "b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1", false),
                new GhBranch("fix/timeout-handling", "c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d2", false));
    }

    @Override
    public List<GhCommit> listCommits(String token, String fullName, String branch) {
        GhRepo r = getRepository(token, fullName);
        String base = r.htmlUrl() + "/commit/";
        return List.of(
                new GhCommit("a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0", "Add idempotency key validation to POST /payments",
                        "Ada Lovelace", "ada-demo", T0.plus(5, ChronoUnit.DAYS), base + "a1b2c3d"),
                new GhCommit("d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d2e3", "Increase upstream timeout to 10s",
                        "Grace Hopper", "grace-demo", T0.plus(4, ChronoUnit.DAYS), base + "d4e5f6a"),
                new GhCommit("e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d2e3f4", "Return 409 on duplicate charge",
                        "Alan Turing", "alan-demo", T0.plus(2, ChronoUnit.DAYS), base + "e5f6a7b"));
    }

    @Override
    public List<GhPull> listPulls(String token, String fullName, String state) {
        GhRepo r = getRepository(token, fullName);
        return Stream.of(
                new GhPull(42, "Add idempotency keys to payment creation", "open", "ada-demo", false,
                        r.htmlUrl() + "/pull/42", "feature/idempotency-keys", "main", T0.plus(4, ChronoUnit.DAYS), T0.plus(5, ChronoUnit.DAYS)),
                new GhPull(41, "Fix timeout handling for slow upstreams", "open", "grace-demo", true,
                        r.htmlUrl() + "/pull/41", "fix/timeout-handling", "main", T0.plus(3, ChronoUnit.DAYS), T0.plus(4, ChronoUnit.DAYS)),
                new GhPull(38, "Return 409 on duplicate charge", "merged", "alan-demo", false,
                        r.htmlUrl() + "/pull/38", "fix/duplicate-charge", "main", T0.plus(1, ChronoUnit.DAYS), T0.plus(2, ChronoUnit.DAYS)))
                .filter(p -> matches(p.state(), state)).toList();
    }

    @Override
    public List<GhIssue> listIssues(String token, String fullName, String state) {
        GhRepo r = getRepository(token, fullName);
        return Stream.of(
                new GhIssue(17, "Duplicate charges when client retries", "open", "alan-demo", r.htmlUrl() + "/issues/17", T0),
                new GhIssue(12, "Document webhook signature verification", "open", "ada-demo", r.htmlUrl() + "/issues/12", T0))
                .filter(i -> matches(i.state(), state)).toList();
    }

    /** Applies the open/closed/all filter the way GitHub does. */
    private static boolean matches(String itemState, String requested) {
        return switch (GithubApiClient.state(requested)) {
            case "open" -> itemState.equals("open");
            case "closed" -> !itemState.equals("open");
            default -> true;
        };
    }

    @Override
    public GhPull getPull(String token, String fullName, int number) {
        return listPulls(token, fullName, "all").stream().filter(p -> p.number() == number).findFirst()
                .orElseThrow(() -> ApiException.notFound("Demo pull request"));
    }

    @Override
    public GhIssue getIssue(String token, String fullName, int number) {
        return listIssues(token, fullName, "all").stream().filter(i -> i.number() == number).findFirst()
                .orElseThrow(() -> ApiException.notFound("Demo issue"));
    }
}
