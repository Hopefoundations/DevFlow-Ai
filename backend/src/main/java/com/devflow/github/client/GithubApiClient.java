package com.devflow.github.client;

import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import com.devflow.github.client.GithubModels.GhBranch;
import com.devflow.github.client.GithubModels.GhCommit;
import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import com.devflow.github.client.GithubModels.GhRepo;
import com.devflow.github.client.GithubModels.GhUser;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Real GitHub REST API client (https://docs.github.com/rest). */
@Component
public class GithubApiClient implements GithubGateway {

    private static final Pattern FULL_NAME = Pattern.compile("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$");

    private final RestClient rest;

    public GithubApiClient(DevFlowProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(15_000);
        this.rest = RestClient.builder()
                .baseUrl(properties.github().apiBaseUrl())
                .requestFactory(factory)
                .defaultHeader("Accept", "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader("User-Agent", "DevFlow-AI")
                .build();
    }

    @Override
    public GhUser getUser(String token) {
        ResponseEntity<JsonNode> resp = call(() -> rest.get().uri("/user")
                .header("Authorization", "Bearer " + token).retrieve().toEntity(JsonNode.class));
        JsonNode n = resp.getBody();
        String scopes = resp.getHeaders().getFirst("X-OAuth-Scopes");
        return new GhUser(n.path("id").asLong(), n.path("login").asText(), text(n, "name"), text(n, "avatar_url"), scopes);
    }

    @Override
    public List<GhRepo> listRepositories(String token) {
        JsonNode arr = get(token, "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member");
        return map(arr, GithubApiClient::repo);
    }

    @Override
    public GhRepo getRepository(String token, String fullName) {
        return repo(get(token, "/repos/" + checkName(fullName)));
    }

    @Override
    public List<GhBranch> listBranches(String token, String fullName) {
        return map(get(token, "/repos/" + checkName(fullName) + "/branches?per_page=100"),
                n -> new GhBranch(n.path("name").asText(), n.path("commit").path("sha").asText(), n.path("protected").asBoolean()));
    }

    @Override
    public List<GhCommit> listCommits(String token, String fullName, String branch) {
        String path = UriComponentsBuilder.fromPath("/repos/" + checkName(fullName) + "/commits")
                .queryParam("per_page", 30)
                .queryParamIfPresent("sha", java.util.Optional.ofNullable(branch).filter(b -> !b.isBlank()))
                .encode().build().toUriString();
        return map(get(token, path), n -> new GhCommit(n.path("sha").asText(),
                n.path("commit").path("message").asText(), n.path("commit").path("author").path("name").asText(null),
                n.path("author").path("login").asText(null), instant(n.path("commit").path("author").path("date")),
                n.path("html_url").asText()));
    }

    @Override
    public List<GhPull> listPulls(String token, String fullName, String state) {
        return map(get(token, "/repos/" + checkName(fullName) + "/pulls?per_page=30&state=" + state(state)), GithubApiClient::pull);
    }

    @Override
    public List<GhIssue> listIssues(String token, String fullName, String state) {
        List<GhIssue> out = new ArrayList<>();
        for (JsonNode n : get(token, "/repos/" + checkName(fullName) + "/issues?per_page=30&state=" + state(state))) {
            if (!n.has("pull_request")) { // the issues API also returns PRs
                out.add(issue(n));
            }
        }
        return out;
    }

    @Override
    public GhPull getPull(String token, String fullName, int number) {
        return pull(get(token, "/repos/" + checkName(fullName) + "/pulls/" + number));
    }

    @Override
    public GhIssue getIssue(String token, String fullName, int number) {
        return issue(get(token, "/repos/" + checkName(fullName) + "/issues/" + number));
    }

    // ------------------------------------------------------------------ helpers

    private JsonNode get(String token, String path) {
        return call(() -> rest.get().uri(path).header("Authorization", "Bearer " + token)
                .retrieve().toEntity(JsonNode.class)).getBody();
    }

    private <T> T call(java.util.function.Supplier<T> fn) {
        try {
            return fn.get();
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.value() == 401) {
                throw new InvalidTokenException();
            }
            if (code.value() == 404) {
                throw ApiException.notFound("GitHub resource (or the token lacks access to it)");
            }
            if (code.value() == 403 || code.value() == 429) {
                throw ApiException.badGateway("GitHub refused the request (rate limit or missing permission)");
            }
            throw ApiException.badGateway("GitHub returned HTTP " + code.value());
        } catch (ResourceAccessException e) {
            throw ApiException.badGateway("Could not reach GitHub: " + e.getMostSpecificCause().getClass().getSimpleName());
        }
    }

    static String checkName(String fullName) {
        if (fullName == null || !FULL_NAME.matcher(fullName).matches()) {
            throw ApiException.badRequest("Invalid repository name; expected owner/repo");
        }
        return fullName;
    }

    /** GitHub's state filter: open (the default), closed (includes merged pull requests) or all. */
    static String state(String s) {
        String v = s == null ? "open" : s.toLowerCase(Locale.ROOT);
        return switch (v) {
            case "open", "closed", "all" -> v;
            default -> "open";
        };
    }

    private static <T> List<T> map(JsonNode arr, Function<JsonNode, T> fn) {
        List<T> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            arr.forEach(n -> out.add(fn.apply(n)));
        }
        return out;
    }

    private static GhRepo repo(JsonNode n) {
        return new GhRepo(n.path("id").asLong(), n.path("full_name").asText(), text(n, "description"),
                n.path("private").asBoolean(), text(n, "default_branch"), n.path("html_url").asText(),
                text(n, "language"), n.path("stargazers_count").asInt(), instant(n.path("updated_at")));
    }

    private static GhPull pull(JsonNode n) {
        String state = n.path("merged_at").isTextual() ? "merged" : n.path("state").asText();
        return new GhPull(n.path("number").asInt(), n.path("title").asText(), state,
                n.path("user").path("login").asText(null), n.path("draft").asBoolean(), n.path("html_url").asText(),
                n.path("head").path("ref").asText(null), n.path("base").path("ref").asText(null),
                instant(n.path("created_at")), instant(n.path("updated_at")));
    }

    private static GhIssue issue(JsonNode n) {
        return new GhIssue(n.path("number").asInt(), n.path("title").asText(), n.path("state").asText(),
                n.path("user").path("login").asText(null), n.path("html_url").asText(), instant(n.path("created_at")));
    }

    private static String text(JsonNode n, String field) {
        return n.path(field).isTextual() ? n.path(field).asText() : null;
    }

    private static Instant instant(JsonNode n) {
        try {
            return n.isTextual() ? Instant.parse(n.asText()) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
