package com.devflow.apiclient.service;

import com.devflow.apiclient.domain.ApiRequest;
import com.devflow.apiclient.dto.ApiDtos.ExecuteRequest;
import com.devflow.apiclient.dto.ApiDtos.ExecutionResultDto;
import com.devflow.apiclient.execution.HttpExecutor;
import com.devflow.apiclient.execution.HttpExecutor.HttpResult;
import com.devflow.apiclient.execution.UrlSafetyValidator;
import com.devflow.apiclient.execution.VariableResolver;
import com.devflow.apiclient.repository.ApiRequestRepository;
import com.devflow.common.error.ApiException;
import com.devflow.common.ratelimit.RateLimiter;
import com.devflow.common.security.SensitiveDataRedactor;
import com.devflow.common.web.KeyValue;
import com.devflow.config.DevFlowProperties;
import com.devflow.monitoring.ApiExecutionLog;
import com.devflow.monitoring.MonitoringService;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.core5.http.ContentType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Executes API Workspace requests: resolves {{variables}}, validates the destination, performs the
 * call through {@link HttpExecutor} and stores a redacted execution log for history and monitoring.
 */
@Service
public class ApiExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ApiExecutionService.class);
    private static final Pattern HEADER_NAME = Pattern.compile("^[!#$%&'*+.^_`|~0-9A-Za-z-]{1,256}$");
    private static final Set<String> FORBIDDEN_HEADERS = Set.of(
            "host", "content-length", "transfer-encoding", "connection", "keep-alive", "upgrade", "te", "trailer",
            "proxy-connection", "expect");
    private static final int LOG_BODY_LIMIT = 32 * 1024;

    private final WorkspaceAccessService access;
    private final EnvironmentService environments;
    private final ApiRequestRepository requests;
    private final UrlSafetyValidator validator;
    private final HttpExecutor executor;
    private final MonitoringService monitoring;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;
    private final DevFlowProperties.HttpClient cfg;

    public ApiExecutionService(WorkspaceAccessService access, EnvironmentService environments,
                               ApiRequestRepository requests, UrlSafetyValidator validator, HttpExecutor executor,
                               MonitoringService monitoring, RateLimiter rateLimiter, ObjectMapper objectMapper,
                               DevFlowProperties properties) {
        this.access = access;
        this.environments = environments;
        this.requests = requests;
        this.validator = validator;
        this.executor = executor;
        this.monitoring = monitoring;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.cfg = properties.httpClient();
    }

    public ExecutionResultDto execute(UUID workspaceId, UUID userId, ExecuteRequest req) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        rateLimiter.check("exec:" + userId, 60, Duration.ofMinutes(1));

        if (req.requestId() != null && requests.findInWorkspace(req.requestId(), workspaceId).isEmpty()) {
            throw ApiException.notFound("Saved request");
        }

        Map<String, String> vars = req.environmentId() == null ? Map.of()
                : environments.resolveVariables(workspaceId, req.environmentId());
        Set<String> secretNames = req.environmentId() == null ? Set.of()
                : environments.secretNames(workspaceId, req.environmentId());
        List<String> secretValues = secretNames.stream().map(vars::get)
                .filter(v -> v != null && v.length() >= 4).toList();
        Set<String> unresolved = new TreeSet<>();

        // 1. Resolve variables and build the final URL with query parameters
        String url = VariableResolver.resolve(req.url().trim(), vars, unresolved);
        StringBuilder query = new StringBuilder();
        for (KeyValue p : CollectionService.clean(req.queryParams())) {
            if (!p.isEnabled()) {
                continue;
            }
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append(URLEncoder.encode(VariableResolver.resolve(p.key(), vars, unresolved), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(VariableResolver.resolve(p.value(), vars, unresolved), StandardCharsets.UTF_8));
        }
        if (!query.isEmpty()) {
            url = url + (url.contains("?") ? "&" : "?") + query;
        }
        if (!url.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) {
            url = "https://" + url; // like Postman: assume https when no scheme is given at all
        }

        // 2. Validate destination (scheme, host, SSRF)
        URI uri = validator.validate(url);

        // 3. Headers
        List<KeyValue> headers = new ArrayList<>();
        boolean hasContentType = false;
        for (KeyValue h : CollectionService.clean(req.headers())) {
            if (!h.isEnabled()) {
                continue;
            }
            String name = VariableResolver.resolve(h.key(), vars, unresolved);
            String value = VariableResolver.resolve(h.value(), vars, unresolved);
            if (!HEADER_NAME.matcher(name).matches()) {
                throw ApiException.badRequest("Invalid header name: " + name);
            }
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw ApiException.badRequest("Header values must not contain line breaks: " + name);
            }
            if (FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                continue; // managed by the HTTP client
            }
            hasContentType |= name.equalsIgnoreCase("content-type");
            headers.add(new KeyValue(name, value, true));
        }

        // 4. Body
        ApiRequest.BodyType bodyType = req.bodyType() == null ? ApiRequest.BodyType.NONE : req.bodyType();
        String body = bodyType == ApiRequest.BodyType.NONE ? null : VariableResolver.resolve(req.body(), vars, unresolved);
        if (body != null && body.getBytes(StandardCharsets.UTF_8).length > cfg.maxRequestBodyBytes()) {
            throw ApiException.badRequest("Request body exceeds the " + cfg.maxRequestBodyBytes() + " byte limit");
        }
        if (bodyType == ApiRequest.BodyType.JSON && body != null && !body.isBlank()) {
            try {
                objectMapper.readTree(body);
            } catch (JsonProcessingException e) {
                throw ApiException.badRequest("Body is not valid JSON: " + e.getOriginalMessage());
            }
        }
        ContentType contentType = bodyType == ApiRequest.BodyType.JSON ? ContentType.APPLICATION_JSON : ContentType.TEXT_PLAIN;
        if (hasContentType) {
            String ct = headers.stream().filter(h -> h.key().equalsIgnoreCase("content-type")).findFirst().orElseThrow().value();
            try {
                contentType = ContentType.parse(ct);
            } catch (Exception e) {
                throw ApiException.badRequest("Invalid Content-Type header");
            }
            headers.removeIf(h -> h.key().equalsIgnoreCase("content-type"));
        }

        // 5. Execute
        Duration timeout = req.timeoutMs() == null ? cfg.defaultTimeout()
                : Duration.ofMillis(Math.min(req.timeoutMs(), cfg.maxTimeout().toMillis()));
        HttpResult result = executor.execute(req.method().name(), uri, headers, body, contentType, timeout);

        // 6. Persist a redacted log entry
        boolean binary = !HttpExecutor.isProbablyText(result.contentType());
        String bodyText = binary ? null : HttpExecutor.bodyAsText(result.body(), result.contentType());
        boolean success = result.statusCode() != null && result.statusCode() < 400;

        ApiExecutionLog entry = new ApiExecutionLog();
        entry.setWorkspaceId(workspaceId);
        entry.setRequestId(req.requestId());
        entry.setExecutedBy(userId);
        entry.setMethod(req.method().name());
        entry.setUrl(truncate(redactSecrets(SensitiveDataRedactor.redactText(uri.toString()), secretValues), 4000));
        entry.setHost(uri.getHost().toLowerCase(Locale.ROOT));
        entry.setPath(truncate(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath(), 2000));
        List<KeyValue> loggedHeaders = new ArrayList<>(headers.stream()
                .map(h -> new KeyValue(h.key(), redactSecrets(SensitiveDataRedactor.redactHeaderValue(h.key(), h.value()), secretValues), true))
                .toList());
        if (body != null) {
            loggedHeaders.add(new KeyValue("Content-Type", contentType.toString(), true));
        }
        entry.setRequestHeaders(loggedHeaders);
        entry.setRequestBody(body == null ? null : truncate(redactSecrets(SensitiveDataRedactor.redactText(body), secretValues), LOG_BODY_LIMIT));
        entry.setStatusCode(result.statusCode());
        entry.setSuccess(success);
        entry.setErrorMessage(result.errorMessage() != null ? truncate(result.errorMessage(), 1000)
                : (success ? null : "HTTP " + result.statusCode() + (result.reasonPhrase() == null ? "" : " " + result.reasonPhrase())));
        entry.setDurationMs(result.durationMs());
        entry.setResponseSizeBytes(result.sizeBytes());
        entry.setResponseHeaders(result.headers().stream()
                .map(h -> new KeyValue(h.key(), SensitiveDataRedactor.redactHeaderValue(h.key(), h.value()), true)).toList());
        entry.setResponseBodyPreview(binary ? "[binary content, " + result.sizeBytes() + " bytes]"
                : truncate(bodyText, LOG_BODY_LIMIT));
        entry.setResponseTruncated(result.truncated() || (bodyText != null && bodyText.length() > LOG_BODY_LIMIT));
        monitoring.save(entry);
        log.info("API execution {} {} -> {} in {} ms (workspace {})", req.method(), uri.getHost(),
                result.statusCode() == null ? "error" : result.statusCode(), result.durationMs(), workspaceId);

        return new ExecutionResultDto(entry.getId(), result.statusCode(), result.reasonPhrase(), success,
                result.durationMs(), result.sizeBytes(), result.headers(), bodyText, binary, result.truncated(),
                result.contentType(), result.errorMessage(), entry.getUrl(), List.copyOf(unresolved),
                entry.getCreatedAt() == null ? Instant.now() : entry.getCreatedAt());
    }

    private static String redactSecrets(String text, List<String> secretValues) {
        if (text == null || secretValues.isEmpty()) {
            return text;
        }
        String out = text;
        for (String s : secretValues) {
            out = out.replace(s, SensitiveDataRedactor.REDACTED);
            String encoded = URLEncoder.encode(s, StandardCharsets.UTF_8);
            if (!encoded.equals(s)) {
                out = out.replace(encoded, SensitiveDataRedactor.REDACTED);
            }
        }
        return out;
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max);
    }
}
