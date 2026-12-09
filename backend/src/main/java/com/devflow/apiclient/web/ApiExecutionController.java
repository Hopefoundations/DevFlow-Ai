package com.devflow.apiclient.web;

import com.devflow.apiclient.dto.ApiDtos.ExecuteRequest;
import com.devflow.apiclient.dto.ApiDtos.ExecutionResultDto;
import com.devflow.apiclient.service.ApiExecutionService;
import com.devflow.common.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Sends an HTTP request through the backend. A 200 from this endpoint means "the execution ran";
 * the target API's own status (or network error) is inside the result body.
 */
@RestController
public class ApiExecutionController {

    private final ApiExecutionService service;

    public ApiExecutionController(ApiExecutionService service) {
        this.service = service;
    }

    @PostMapping("/api/workspaces/{workspaceId}/api-execute")
    public ExecutionResultDto execute(@PathVariable UUID workspaceId, @Valid @RequestBody ExecuteRequest request) {
        return service.execute(workspaceId, CurrentUser.id(), request);
    }
}
