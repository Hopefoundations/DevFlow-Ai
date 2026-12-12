package com.devflow.apiclient;

import com.devflow.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Executes real HTTP requests against a local test server. Private networks are explicitly
 * allowed for this test class only; {@link SsrfProtectionIT} covers the secure default.
 */
@TestPropertySource(properties = "devflow.http-client.allow-private-networks=true")
class ApiExecutionIT extends IntegrationTestBase {

    private static HttpServer server;
    private static String baseUrl;

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/hello", ex -> {
            String echo = ex.getRequestHeaders().getFirst("X-Echo");
            byte[] body = ("{\"message\":\"hi\",\"echo\":\"" + echo + "\",\"method\":\"" + ex.getRequestMethod() + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        server.createContext("/missing", ex -> {
            ex.sendResponseHeaders(404, -1);
            ex.close();
        });
        server.createContext("/big", ex -> {
            byte[] chunk = "x".repeat(64 * 1024).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/plain");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                for (int i = 0; i < 40; i++) { // ~2.5 MB, above the 1 MB cap
                    os.write(chunk);
                }
            } catch (Exception ignored) {
                // client stops reading once the cap is reached
            }
        });
        server.createContext("/slow", ex -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Test
    void executesRequestsAndStoresRedactedHistory() throws Exception {
        Session s = register("Exec");
        String ws = "/api/workspaces/" + s.workspaceId();

        JsonNode result = body(mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of(
                        "method", "POST",
                        "url", baseUrl + "/hello?api_key=supersecretvalue",
                        "headers", List.of(Map.of("key", "Authorization", "value", "Bearer top-secret-token-123", "enabled", true),
                                Map.of("key", "X-Echo", "value", "ping", "enabled", true)),
                        "body", "{\"a\":1}",
                        "bodyType", "JSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.contentType").value(org.hamcrest.Matchers.containsString("application/json")))
                .andReturn());
        assertThat(result.get("body").asText()).contains("\"echo\":\"ping\"", "\"method\":\"POST\"");
        assertThat(result.get("durationMs").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(result.get("sizeBytes").asLong()).isPositive();

        String log = mvc.perform(auth(get(ws + "/monitoring/logs/" + result.get("logId").asText()), s))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(log).contains("[REDACTED]").doesNotContain("top-secret-token-123", "supersecretvalue");
    }

    @Test
    void namesUndefinedUrlVariablesAndUsesDefinedOnes() throws Exception {
        Session s = register("Vars");
        String ws = "/api/workspaces/" + s.workspaceId();
        String env = body(mvc.perform(authJson(post(ws + "/api-environments"), s, Map.of("name", "Test", "variables", List.of(
                        Map.of("key", "base", "value", baseUrl, "enabled", true, "secret", false),
                        Map.of("key", "off", "value", "hello", "enabled", false, "secret", false)))))
                .andReturn()).get("id").asText();

        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", "{{base}}/hello", "environmentId", env)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200));
        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", "{{base}}/hello")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Undefined variable in the URL: {{base}}.")));
        // A variable that is switched off counts as undefined.
        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", "{{base}}/{{off}}", "environmentId", env)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Undefined variable in the URL: {{off}}.")));
    }

    @Test
    void reportsErrorsCapsResponsesAndEnforcesTimeouts() throws Exception {
        Session s = register("Exec2");
        String ws = "/api/workspaces/" + s.workspaceId();

        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", baseUrl + "/missing")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.success").value(false));

        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", baseUrl + "/big")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.truncated").value(true));

        mvc.perform(authJson(post(ws + "/api-execute"), s, Map.of("method", "GET", "url", baseUrl + "/slow", "timeoutMs", 500)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").doesNotExist())
                .andExpect(jsonPath("$.errorMessage").isNotEmpty());

        // Monitoring metrics reflect what just happened.
        mvc.perform(auth(get(ws + "/monitoring/metrics?days=1"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.failures").value(2))
                // Requests with no HTTP response (the timeout) are not reported as a fake status code.
                .andExpect(jsonPath("$.statusCodes.length()").value(2))
                .andExpect(jsonPath("$.statusCodes[*].statusCode", org.hamcrest.Matchers.containsInAnyOrder(200, 404)));
        // Filters: "error" = no HTTP response at all (timeout), 4xx = the 404, success=false = both.
        mvc.perform(auth(get(ws + "/monitoring/logs?statusClass=error"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(auth(get(ws + "/monitoring/logs?statusClass=4xx"), s))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].statusCode").value(404));
        mvc.perform(auth(get(ws + "/monitoring/logs?success=false"), s))
                .andExpect(jsonPath("$.totalItems").value(2));
    }
}
