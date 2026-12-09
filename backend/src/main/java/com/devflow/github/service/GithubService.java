package com.devflow.github.service;

import com.devflow.activity.ActivityService;
import com.devflow.common.crypto.EncryptionService;
import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import com.devflow.github.client.DemoGithubGateway;
import com.devflow.github.client.GithubApiClient;
import com.devflow.github.client.GithubGateway;
import com.devflow.github.client.GithubModels.GhBranch;
import com.devflow.github.client.GithubModels.GhCommit;
import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import com.devflow.github.client.GithubModels.GhRepo;
import com.devflow.github.client.GithubModels.GhUser;
import com.devflow.github.domain.GithubConnection;
import com.devflow.github.domain.GithubRepository;
import com.devflow.github.dto.GithubDtos.AuthorizeUrlDto;
import com.devflow.github.dto.GithubDtos.AvailableRepoDto;
import com.devflow.github.dto.GithubDtos.ConfigStatusDto;
import com.devflow.github.dto.GithubDtos.ConnectionDto;
import com.devflow.github.dto.GithubDtos.LinkTaskRequest;
import com.devflow.github.dto.GithubDtos.RepositoryDto;
import com.devflow.github.repository.GithubConnectionRepository;
import com.devflow.github.repository.GithubRepositoryRepository;
import com.devflow.task.domain.Task;
import com.devflow.task.domain.TaskGithubLink;
import com.devflow.task.dto.TaskDtos.GithubLinkDto;
import com.devflow.task.repository.TaskGithubLinkRepository;
import com.devflow.task.service.TaskService;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class GithubService {

    private static final Logger log = LoggerFactory.getLogger(GithubService.class);

    private final GithubConnectionRepository connections;
    private final GithubRepositoryRepository repositories;
    private final TaskGithubLinkRepository taskLinks;
    private final TaskService taskService;
    private final GithubApiClient apiClient;
    private final DemoGithubGateway demoGateway;
    private final GithubOAuthClient oauthClient;
    private final OAuthStateCodec stateCodec;
    private final EncryptionService encryption;
    private final WorkspaceAccessService access;
    private final ActivityService activity;
    private final DevFlowProperties properties;
    private final TransactionTemplate tx;

    public GithubService(GithubConnectionRepository connections, GithubRepositoryRepository repositories,
                         TaskGithubLinkRepository taskLinks, TaskService taskService, GithubApiClient apiClient,
                         DemoGithubGateway demoGateway, GithubOAuthClient oauthClient, OAuthStateCodec stateCodec,
                         EncryptionService encryption, WorkspaceAccessService access, ActivityService activity,
                         DevFlowProperties properties, PlatformTransactionManager txManager) {
        this.tx = new TransactionTemplate(txManager);
        this.connections = connections;
        this.repositories = repositories;
        this.taskLinks = taskLinks;
        this.taskService = taskService;
        this.apiClient = apiClient;
        this.demoGateway = demoGateway;
        this.oauthClient = oauthClient;
        this.stateCodec = stateCodec;
        this.encryption = encryption;
        this.access = access;
        this.activity = activity;
        this.properties = properties;
    }

    public ConfigStatusDto configStatus() {
        DevFlowProperties.Github gh = properties.github();
        return new ConfigStatusDto(gh.oauthConfigured(), gh.demoModeEnabled(), gh.redirectUri());
    }

    @Transactional(readOnly = true)
    public ConnectionDto connection(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return connections.findByWorkspaceId(workspaceId).map(GithubService::toDto)
                .orElse(new ConnectionDto(false, null, null, null, null, null, false, null));
    }

    // ------------------------------------------------------------------ connecting

    public AuthorizeUrlDto startOAuth(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        DevFlowProperties.Github gh = properties.github();
        if (!gh.oauthConfigured()) {
            throw ApiException.notConfigured("GitHub OAuth is not configured. Set GITHUB_CLIENT_ID, GITHUB_CLIENT_SECRET "
                    + "and GITHUB_OAUTH_REDIRECT_URI (see docs/CONFIGURATION.md), or connect with a personal access token.");
        }
        String url = UriComponentsBuilder.fromUriString(gh.oauthBaseUrl() + "/login/oauth/authorize")
                .queryParam("client_id", gh.clientId())
                .queryParam("redirect_uri", gh.redirectUri())
                .queryParam("scope", "repo read:user")
                .queryParam("state", stateCodec.encode(workspaceId, userId))
                .queryParam("allow_signup", "false")
                .encode().build().toUriString();
        return new AuthorizeUrlDto(url);
    }

    /**
     * Handles GitHub's redirect. Returns the frontend URL to send the browser to.
     * Not @Transactional: failures are turned into a redirect, and only the final save runs in a transaction.
     */
    public String completeOAuth(String code, String state, String error) {
        String base = properties.frontendUrl().replaceAll("/+$", "") + "/github";
        if (error != null) {
            return base + "?status=error&message=" + encode("GitHub authorization was cancelled or denied");
        }
        OAuthStateCodec.State s = stateCodec.decode(state);
        if (s == null || code == null || code.isBlank() || code.length() > 200) {
            return base + "?status=error&message=" + encode("Invalid or expired authorization request. Please try again.");
        }
        try {
            access.require(s.workspaceId(), s.userId(), WorkspaceRole.ADMIN);
            String token = oauthClient.exchangeCode(code);
            GhUser user = apiClient.getUser(token);
            tx.executeWithoutResult(st -> save(s.workspaceId(), s.userId(), GithubConnection.Type.OAUTH, user, token));
            return base + "?status=connected";
        } catch (ApiException | GithubGateway.InvalidTokenException e) {
            log.info("GitHub OAuth completion failed: {}", e.getMessage());
            return base + "?status=error&message=" + encode(e.getMessage());
        }
    }

    @Transactional
    public ConnectionDto connectWithToken(UUID workspaceId, UUID userId, String token) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        GhUser user;
        try {
            user = apiClient.getUser(token.trim());
        } catch (GithubGateway.InvalidTokenException e) {
            throw ApiException.badRequest("GitHub rejected this token. Check that it is valid and not expired.");
        }
        return toDto(save(workspaceId, userId, GithubConnection.Type.PERSONAL_TOKEN, user, token.trim()));
    }

    @Transactional
    public ConnectionDto connectDemo(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        if (!properties.github().demoModeEnabled()) {
            throw ApiException.notConfigured("Demo mode is disabled. Set DEVFLOW_GITHUB_DEMO_MODE=true (development only).");
        }
        return toDto(save(workspaceId, userId, GithubConnection.Type.DEMO, demoGateway.getUser(null), null));
    }

    @Transactional
    public void disconnect(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        connections.findByWorkspaceId(workspaceId).ifPresent(c -> {
            connections.delete(c); // selected repositories cascade
            activity.record(workspaceId, null, userId, "github.disconnected", "GITHUB", c.getId(),
                    "Disconnected GitHub account " + c.getGithubLogin());
        });
    }

    private GithubConnection save(UUID workspaceId, UUID userId, GithubConnection.Type type, GhUser user, String token) {
        GithubConnection c = connections.findByWorkspaceId(workspaceId).orElseGet(GithubConnection::new);
        if (c.getId() != null && (c.getType() == GithubConnection.Type.DEMO) != (type == GithubConnection.Type.DEMO)) {
            // switching between demo and real data: drop repositories selected from the other source
            connections.delete(c);
            connections.flush();
            c = new GithubConnection();
        }
        c.setWorkspaceId(workspaceId);
        c.setType(type);
        c.setGithubLogin(user.login());
        c.setGithubUserId(type == GithubConnection.Type.DEMO ? null : user.id());
        c.setEncryptedAccessToken(token == null ? null : encryption.encrypt(token));
        c.setScopes(user.scopes());
        c.setStatus(GithubConnection.Status.ACTIVE);
        c.setLastError(null);
        c.setConnectedBy(userId);
        connections.save(c);
        activity.record(workspaceId, null, userId, "github.connected", "GITHUB", c.getId(),
                "Connected GitHub account " + user.login() + " (" + type + ")");
        return c;
    }

    // ------------------------------------------------------------------ repositories

    public List<AvailableRepoDto> availableRepositories(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Ctx ctx = ctx(workspaceId);
        Set<Long> selected = repositories.findByWorkspaceIdOrderByFullNameAsc(workspaceId).stream()
                .map(GithubRepository::getGithubRepoId).collect(Collectors.toSet());
        return guard(ctx, g -> g.listRepositories(ctx.token)).stream()
                .map(r -> new AvailableRepoDto(r.id(), r.fullName(), r.description(), r.privateRepo(), r.language(),
                        r.stars(), r.updatedAt(), selected.contains(r.id())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RepositoryDto> selectedRepositories(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        return repositories.findByWorkspaceIdOrderByFullNameAsc(workspaceId).stream().map(GithubService::toDto).toList();
    }

    @Transactional
    public RepositoryDto selectRepository(UUID workspaceId, UUID userId, String fullName) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        Ctx ctx = ctx(workspaceId);
        GhRepo r = guard(ctx, g -> g.getRepository(ctx.token, fullName.trim()));
        if (repositories.existsByWorkspaceIdAndGithubRepoId(workspaceId, r.id())) {
            throw ApiException.conflict("Repository is already selected");
        }
        GithubRepository repo = new GithubRepository();
        repo.setWorkspaceId(workspaceId);
        repo.setConnectionId(ctx.connection.getId());
        repo.setGithubRepoId(r.id());
        repo.setFullName(r.fullName());
        repo.setDescription(r.description() != null && r.description().length() > 1000 ? r.description().substring(0, 1000) : r.description());
        repo.setPrivateRepo(r.privateRepo());
        repo.setDefaultBranch(r.defaultBranch());
        repo.setHtmlUrl(r.htmlUrl());
        repo.setLanguage(r.language());
        repo.setStars(r.stars());
        repositories.save(repo);
        activity.record(workspaceId, null, userId, "github.repo_selected", "GITHUB", repo.getId(),
                "Added repository " + r.fullName());
        return toDto(repo);
    }

    @Transactional
    public void removeRepository(UUID workspaceId, UUID userId, UUID repositoryId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        repositories.delete(loadRepo(workspaceId, repositoryId));
    }

    public List<GhBranch> branches(UUID workspaceId, UUID userId, UUID repositoryId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        GithubRepository repo = loadRepo(workspaceId, repositoryId);
        Ctx ctx = ctx(workspaceId);
        return guard(ctx, g -> g.listBranches(ctx.token, repo.getFullName()));
    }

    public List<GhCommit> commits(UUID workspaceId, UUID userId, UUID repositoryId, String branch) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        GithubRepository repo = loadRepo(workspaceId, repositoryId);
        Ctx ctx = ctx(workspaceId);
        return guard(ctx, g -> g.listCommits(ctx.token, repo.getFullName(), branch));
    }

    public List<GhPull> pulls(UUID workspaceId, UUID userId, UUID repositoryId, String state) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        GithubRepository repo = loadRepo(workspaceId, repositoryId);
        Ctx ctx = ctx(workspaceId);
        return guard(ctx, g -> g.listPulls(ctx.token, repo.getFullName(), state));
    }

    public List<GhIssue> issues(UUID workspaceId, UUID userId, UUID repositoryId, String state) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        GithubRepository repo = loadRepo(workspaceId, repositoryId);
        Ctx ctx = ctx(workspaceId);
        return guard(ctx, g -> g.listIssues(ctx.token, repo.getFullName(), state));
    }

    // ------------------------------------------------------------------ task links

    @Transactional
    public GithubLinkDto linkTask(UUID workspaceId, UUID taskId, UUID userId, LinkTaskRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        Task task = taskService.load(workspaceId, taskId);
        GithubRepository repo = loadRepo(workspaceId, request.repositoryId());
        if (taskLinks.existsByTaskIdAndRepositoryFullNameAndLinkTypeAndNumber(taskId, repo.getFullName(),
                request.type(), request.number())) {
            throw ApiException.conflict("This task is already linked to that item");
        }
        Ctx ctx = ctx(workspaceId);
        TaskGithubLink link = new TaskGithubLink();
        link.setTask(task);
        link.setRepositoryId(repo.getId());
        link.setRepositoryFullName(repo.getFullName());
        link.setLinkType(request.type());
        link.setNumber(request.number());
        if (request.type() == TaskGithubLink.LinkType.PULL_REQUEST) {
            GhPull pr = guard(ctx, g -> g.getPull(ctx.token, repo.getFullName(), request.number()));
            link.setTitle(truncate(pr.title()));
            link.setUrl(pr.htmlUrl());
            link.setState(pr.state());
        } else {
            GhIssue issue = guard(ctx, g -> g.getIssue(ctx.token, repo.getFullName(), request.number()));
            link.setTitle(truncate(issue.title()));
            link.setUrl(issue.htmlUrl());
            link.setState(issue.state());
        }
        taskLinks.save(link);
        activity.record(workspaceId, task.getProject().getId(), userId, "task.github_linked", "TASK", taskId,
                "Linked \"" + task.getTitle() + "\" to " + repo.getFullName() + "#" + request.number());
        return TaskService.toLinkDto(link);
    }

    @Transactional
    public void unlinkTask(UUID workspaceId, UUID taskId, UUID linkId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        taskService.load(workspaceId, taskId);
        TaskGithubLink link = taskLinks.findById(linkId).filter(l -> l.getTask().getId().equals(taskId))
                .orElseThrow(() -> ApiException.notFound("GitHub link"));
        taskLinks.delete(link);
    }

    // ------------------------------------------------------------------ helpers

    private record Ctx(GithubConnection connection, GithubGateway gateway, String token) {
    }

    private Ctx ctx(UUID workspaceId) {
        GithubConnection c = connections.findByWorkspaceId(workspaceId)
                .orElseThrow(() -> ApiException.notConfigured("GitHub is not connected for this workspace"));
        if (c.getType() == GithubConnection.Type.DEMO) {
            if (!properties.github().demoModeEnabled()) {
                throw ApiException.notConfigured("This workspace uses a demo GitHub connection but demo mode is disabled. Reconnect GitHub.");
            }
            return new Ctx(c, demoGateway, null);
        }
        return new Ctx(c, apiClient, encryption.decrypt(c.getEncryptedAccessToken()));
    }

    /** Runs a GitHub call and marks the connection as ERROR if the token was rejected. */
    private <T> T guard(Ctx ctx, Function<GithubGateway, T> call) {
        try {
            T result = call.apply(ctx.gateway);
            if (ctx.connection.getStatus() == GithubConnection.Status.ERROR) {
                updateStatus(ctx.connection.getId(), GithubConnection.Status.ACTIVE, null);
            }
            return result;
        } catch (GithubGateway.InvalidTokenException e) {
            updateStatus(ctx.connection.getId(), GithubConnection.Status.ERROR, e.getMessage());
            throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "GITHUB_TOKEN_INVALID", e.getMessage());
        }
    }

    private void updateStatus(UUID connectionId, GithubConnection.Status status, String error) {
        connections.findById(connectionId).ifPresent(c -> {
            c.setStatus(status);
            c.setLastError(error);
            connections.save(c);
        });
    }

    private GithubRepository loadRepo(UUID workspaceId, UUID repositoryId) {
        return repositories.findByIdAndWorkspaceId(repositoryId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Repository"));
    }

    private static String truncate(String s) {
        return s == null ? "" : (s.length() > 500 ? s.substring(0, 500) : s);
    }

    private static String encode(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static ConnectionDto toDto(GithubConnection c) {
        return new ConnectionDto(true, c.getType(), c.getGithubLogin(), c.getStatus(), c.getScopes(), c.getLastError(),
                c.getType() == GithubConnection.Type.DEMO, c.getCreatedAt());
    }

    private static RepositoryDto toDto(GithubRepository r) {
        return new RepositoryDto(r.getId(), r.getGithubRepoId(), r.getFullName(), r.getDescription(), r.isPrivateRepo(),
                r.getDefaultBranch(), r.getHtmlUrl(), r.getLanguage(), r.getStars(), r.getCreatedAt());
    }
}
