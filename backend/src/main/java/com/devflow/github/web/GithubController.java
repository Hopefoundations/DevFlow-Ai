package com.devflow.github.web;

import com.devflow.common.security.CurrentUser;
import com.devflow.github.client.GithubModels.GhBranch;
import com.devflow.github.client.GithubModels.GhCommit;
import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import com.devflow.github.dto.GithubDtos.AuthorizeUrlDto;
import com.devflow.github.dto.GithubDtos.AvailableRepoDto;
import com.devflow.github.dto.GithubDtos.ConfigStatusDto;
import com.devflow.github.dto.GithubDtos.ConnectTokenRequest;
import com.devflow.github.dto.GithubDtos.ConnectionDto;
import com.devflow.github.dto.GithubDtos.LinkTaskRequest;
import com.devflow.github.dto.GithubDtos.RepositoryDto;
import com.devflow.github.dto.GithubDtos.SelectRepositoryRequest;
import com.devflow.github.service.GithubService;
import com.devflow.task.dto.TaskDtos.GithubLinkDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
public class GithubController {

    private static final String WS = "/api/workspaces/{workspaceId}/github";

    private final GithubService service;

    public GithubController(GithubService service) {
        this.service = service;
    }

    @GetMapping("/api/github/config")
    public ConfigStatusDto config() {
        return service.configStatus();
    }

    /** Public: GitHub redirects the browser here after the user approves access. */
    @GetMapping("/api/github/oauth/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error) {
        String target = service.completeOAuth(code, state, error);
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, URI.create(target).toString()).build();
    }

    @GetMapping(WS + "/connection")
    public ConnectionDto connection(@PathVariable UUID workspaceId) {
        return service.connection(workspaceId, CurrentUser.id());
    }

    @DeleteMapping(WS + "/connection")
    public ResponseEntity<Void> disconnect(@PathVariable UUID workspaceId) {
        service.disconnect(workspaceId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(WS + "/oauth/start")
    public AuthorizeUrlDto startOAuth(@PathVariable UUID workspaceId) {
        return service.startOAuth(workspaceId, CurrentUser.id());
    }

    @PostMapping(WS + "/connect-token")
    public ConnectionDto connectToken(@PathVariable UUID workspaceId, @Valid @RequestBody ConnectTokenRequest request) {
        return service.connectWithToken(workspaceId, CurrentUser.id(), request.token());
    }

    @PostMapping(WS + "/connect-demo")
    public ConnectionDto connectDemo(@PathVariable UUID workspaceId) {
        return service.connectDemo(workspaceId, CurrentUser.id());
    }

    @GetMapping(WS + "/available-repositories")
    public List<AvailableRepoDto> available(@PathVariable UUID workspaceId) {
        return service.availableRepositories(workspaceId, CurrentUser.id());
    }

    @GetMapping(WS + "/repositories")
    public List<RepositoryDto> repositories(@PathVariable UUID workspaceId) {
        return service.selectedRepositories(workspaceId, CurrentUser.id());
    }

    @PostMapping(WS + "/repositories")
    @ResponseStatus(HttpStatus.CREATED)
    public RepositoryDto select(@PathVariable UUID workspaceId, @Valid @RequestBody SelectRepositoryRequest request) {
        return service.selectRepository(workspaceId, CurrentUser.id(), request.fullName());
    }

    @DeleteMapping(WS + "/repositories/{repositoryId}")
    public ResponseEntity<Void> remove(@PathVariable UUID workspaceId, @PathVariable UUID repositoryId) {
        service.removeRepository(workspaceId, CurrentUser.id(), repositoryId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(WS + "/repositories/{repositoryId}/branches")
    public List<GhBranch> branches(@PathVariable UUID workspaceId, @PathVariable UUID repositoryId) {
        return service.branches(workspaceId, CurrentUser.id(), repositoryId);
    }

    @GetMapping(WS + "/repositories/{repositoryId}/commits")
    public List<GhCommit> commits(@PathVariable UUID workspaceId, @PathVariable UUID repositoryId,
                                  @RequestParam(required = false) String branch) {
        return service.commits(workspaceId, CurrentUser.id(), repositoryId, branch);
    }

    @GetMapping(WS + "/repositories/{repositoryId}/pulls")
    public List<GhPull> pulls(@PathVariable UUID workspaceId, @PathVariable UUID repositoryId,
                              @RequestParam(defaultValue = "open") String state) {
        return service.pulls(workspaceId, CurrentUser.id(), repositoryId, state);
    }

    @GetMapping(WS + "/repositories/{repositoryId}/issues")
    public List<GhIssue> issues(@PathVariable UUID workspaceId, @PathVariable UUID repositoryId,
                                @RequestParam(defaultValue = "open") String state) {
        return service.issues(workspaceId, CurrentUser.id(), repositoryId, state);
    }

    @PostMapping("/api/workspaces/{workspaceId}/tasks/{taskId}/github-links")
    @ResponseStatus(HttpStatus.CREATED)
    public GithubLinkDto link(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                              @Valid @RequestBody LinkTaskRequest request) {
        return service.linkTask(workspaceId, taskId, CurrentUser.id(), request);
    }

    @DeleteMapping("/api/workspaces/{workspaceId}/tasks/{taskId}/github-links/{linkId}")
    public ResponseEntity<Void> unlink(@PathVariable UUID workspaceId, @PathVariable UUID taskId,
                                       @PathVariable UUID linkId) {
        service.unlinkTask(workspaceId, taskId, linkId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }
}
