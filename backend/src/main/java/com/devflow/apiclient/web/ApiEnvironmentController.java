package com.devflow.apiclient.web;

import com.devflow.apiclient.dto.ApiDtos.EnvironmentDto;
import com.devflow.apiclient.dto.ApiDtos.EnvironmentRequest;
import com.devflow.apiclient.service.EnvironmentService;
import com.devflow.common.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/api-environments")
public class ApiEnvironmentController {

    private final EnvironmentService service;

    public ApiEnvironmentController(EnvironmentService service) {
        this.service = service;
    }

    @GetMapping
    public List<EnvironmentDto> list(@PathVariable UUID workspaceId) {
        return service.list(workspaceId, CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EnvironmentDto create(@PathVariable UUID workspaceId, @Valid @RequestBody EnvironmentRequest request) {
        return service.create(workspaceId, CurrentUser.id(), request);
    }

    @PutMapping("/{environmentId}")
    public EnvironmentDto update(@PathVariable UUID workspaceId, @PathVariable UUID environmentId,
                                 @Valid @RequestBody EnvironmentRequest request) {
        return service.update(workspaceId, environmentId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{environmentId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId, @PathVariable UUID environmentId) {
        service.delete(workspaceId, environmentId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }
}
