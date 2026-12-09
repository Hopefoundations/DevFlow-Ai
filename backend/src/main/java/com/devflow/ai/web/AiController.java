package com.devflow.ai.web;

import com.devflow.ai.dto.AiDtos.ChatRequest;
import com.devflow.ai.dto.AiDtos.ChatResponse;
import com.devflow.ai.dto.AiDtos.ConfigDto;
import com.devflow.ai.dto.AiDtos.ConfigRequest;
import com.devflow.ai.dto.AiDtos.StatusDto;
import com.devflow.ai.dto.AiDtos.TestResult;
import com.devflow.ai.service.AiAssistantService;
import com.devflow.ai.service.AiConfigService;
import com.devflow.common.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/ai")
public class AiController {

    public record AnalyzeRequest(@Size(max = 5000) String question) {
    }

    private final AiAssistantService assistant;
    private final AiConfigService configService;

    public AiController(AiAssistantService assistant, AiConfigService configService) {
        this.assistant = assistant;
        this.configService = configService;
    }

    @GetMapping("/status")
    public StatusDto status(@PathVariable UUID workspaceId) {
        return configService.status(workspaceId, CurrentUser.id());
    }

    @GetMapping("/config")
    public ResponseEntity<ConfigDto> config(@PathVariable UUID workspaceId) {
        ConfigDto dto = configService.get(workspaceId, CurrentUser.id());
        return dto == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(dto);
    }

    @PutMapping("/config")
    public ConfigDto saveConfig(@PathVariable UUID workspaceId, @Valid @RequestBody ConfigRequest request) {
        return configService.save(workspaceId, CurrentUser.id(), request);
    }

    @DeleteMapping("/config")
    public ResponseEntity<Void> deleteConfig(@PathVariable UUID workspaceId) {
        configService.delete(workspaceId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/config/test")
    public TestResult test(@PathVariable UUID workspaceId) {
        return assistant.testConnection(workspaceId, CurrentUser.id());
    }

    @PostMapping("/chat")
    public ChatResponse chat(@PathVariable UUID workspaceId, @Valid @RequestBody ChatRequest request) {
        return assistant.chat(workspaceId, CurrentUser.id(), request);
    }

    @PostMapping("/analyze-execution/{logId}")
    public ChatResponse analyze(@PathVariable UUID workspaceId, @PathVariable UUID logId,
                                @Valid @RequestBody(required = false) AnalyzeRequest request) {
        return assistant.analyzeExecution(workspaceId, CurrentUser.id(), logId, request == null ? null : request.question());
    }
}
