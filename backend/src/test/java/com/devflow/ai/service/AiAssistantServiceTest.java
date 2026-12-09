package com.devflow.ai.service;

import com.devflow.ai.dto.AiDtos.ChatRequest;
import com.devflow.ai.dto.AiDtos.ChatResponse;
import com.devflow.ai.dto.AiDtos.ConfigSource;
import com.devflow.ai.dto.AiDtos.HistoryMessage;
import com.devflow.ai.dto.AiDtos.Mode;
import com.devflow.ai.dto.AiDtos.Source;
import com.devflow.ai.provider.LlmProvider;
import com.devflow.ai.provider.LlmProvider.LlmException;
import com.devflow.ai.provider.LlmProvider.LlmRequest;
import com.devflow.ai.provider.LlmProvider.LlmResult;
import com.devflow.ai.provider.LlmProvider.ProviderSettings;
import com.devflow.ai.provider.LlmProvider.ProviderType;
import com.devflow.common.error.ApiException;
import com.devflow.common.ratelimit.RateLimiter;
import com.devflow.config.DevFlowProperties;
import com.devflow.monitoring.MonitoringService;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiAssistantServiceTest {

    private final UUID ws = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private AiConfigService config;
    private LlmProvider provider;
    private WorkspaceAccessService access;
    private AiAssistantService service;

    @BeforeEach
    void setUp() {
        config = mock(AiConfigService.class);
        provider = mock(LlmProvider.class);
        when(provider.type()).thenReturn(ProviderType.ANTHROPIC);
        access = mock(WorkspaceAccessService.class);
        DevFlowProperties props = mock(DevFlowProperties.class);
        when(props.ai()).thenReturn(new DevFlowProperties.Ai(null, null, null, null, 4000, Duration.ofSeconds(30)));
        service = new AiAssistantService(config, List.of(provider), new FallbackExplainer(), access,
                mock(MonitoringService.class), new RateLimiter(), props);
    }

    private void configureProvider() {
        when(config.effective(ws)).thenReturn(Optional.of(new AiConfigService.Effective(ProviderType.ANTHROPIC,
                new ProviderSettings("key", "claude-opus-5-5", null, Duration.ofSeconds(30)), ConfigSource.WORKSPACE)));
    }

    @Test
    void usesLabelledFallbackWhenNoProviderIsConfigured() {
        when(config.effective(ws)).thenReturn(Optional.empty());

        ChatResponse r = service.chat(ws, user, new ChatRequest(Mode.HTTP_ERROR, "Why a 503?", null, null));

        assertThat(r.source()).isEqualTo(Source.FALLBACK);
        assertThat(r.notice()).contains("not AI analysis");
        assertThat(r.content()).contains("503 Service Unavailable");
        assertThat(r.provider()).isNull();
        verify(provider, never()).complete(any(), any());
        verify(access).require(ws, user, WorkspaceRole.MEMBER);
    }

    @Test
    void redactsSecretsBeforeCallingProvider() {
        configureProvider();
        when(provider.complete(any(), any())).thenReturn(new LlmResult("answer", "claude-opus-5-5", "end_turn", 10, 5));

        ChatResponse r = service.chat(ws, user, new ChatRequest(Mode.API_ANALYSIS,
                "Why does this fail? Authorization: Bearer abcdefghijklmnopqrstuvwxyz",
                "{\"password\":\"hunter2\",\"user\":\"bob\"}",
                List.of(new HistoryMessage("user", "my key is sk-ant-api03-ZZZZZZZZZZZZZZZZZZZZZZZZ"),
                        new HistoryMessage("assistant", "ok"))));

        ArgumentCaptor<LlmRequest> captor = ArgumentCaptor.forClass(LlmRequest.class);
        verify(provider).complete(captor.capture(), any());
        String sent = captor.getValue().messages().toString() + captor.getValue().systemPrompt();
        assertThat(sent).doesNotContain("abcdefghijklmnopqrstuvwxyz", "hunter2", "sk-ant-api03").contains("bob");
        assertThat(captor.getValue().messages()).hasSize(3);
        assertThat(captor.getValue().systemPrompt()).contains("Analyze the API request");

        assertThat(r.source()).isEqualTo(Source.AI);
        assertThat(r.redacted()).isTrue();
        assertThat(r.model()).isEqualTo("claude-opus-5-5");
        assertThat(r.inputTokens()).isEqualTo(10);
    }

    @Test
    void mapsProviderFailuresToClearErrors() {
        configureProvider();
        when(provider.complete(any(), any())).thenThrow(new LlmException(LlmException.Kind.AUTH, "Invalid API key"));

        assertThatThrownBy(() -> service.chat(ws, user, new ChatRequest(null, "hi", null, null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    assertThat(((ApiException) e).getCode()).isEqualTo("AI_AUTH");
                    assertThat(((ApiException) e).getStatus().value()).isEqualTo(502);
                });
    }

    @Test
    void enforcesPerUserRateLimit() {
        when(config.effective(ws)).thenReturn(Optional.empty());
        for (int i = 0; i < 20; i++) {
            service.chat(ws, user, new ChatRequest(null, "404", null, null));
        }
        assertThatThrownBy(() -> service.chat(ws, user, new ChatRequest(null, "404", null, null)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("RATE_LIMITED");
    }
}
