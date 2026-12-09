package com.devflow.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base for integration tests: the real application against a real PostgreSQL (Testcontainers),
 * with Flyway migrations applied. One container is shared by all test classes; tests isolate
 * themselves by registering fresh users. Skipped automatically when Docker is not available.
 */
@SpringBootTest(properties = {
        "devflow.security.jwt-secret=dGVzdC1qd3Qtc2VjcmV0LWZvci1pbnRlZ3JhdGlvbi10ZXN0cy1vbmx5LTEyMzQ1Ng==",
        "devflow.security.encryption-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=",
        "devflow.security.trust-forwarded-headers=false",
        "devflow.security.bootstrap-admin-email=",
        "devflow.github.client-id=",
        "devflow.github.client-secret=",
        "devflow.github.demo-mode-enabled=true",
        "devflow.ai.provider=",
        "devflow.ai.api-key=",
        "devflow.ai.model=",
        "devflow.ai.base-url=",
        "devflow.webhooks.auto-retry-enabled=false",
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class IntegrationTestBase {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        synchronized (POSTGRES) {
            if (!POSTGRES.isRunning()) {
                POSTGRES.start();
            }
        }
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    protected static final String PASSWORD = "Passw0rd!test";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    /** A logged-in test user and their auto-created personal workspace. */
    public record Session(UUID userId, String email, String token, String refreshCookie, UUID workspaceId) {
    }

    /** Each request gets a random client IP so the per-IP auth rate limit never trips across tests. */
    protected static RequestPostProcessor randomIp() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        String ip = "203.0." + r.nextInt(1, 255) + "." + r.nextInt(1, 255);
        return req -> {
            req.setRemoteAddr(ip);
            return req;
        };
    }

    protected Session register(String name) throws Exception {
        String email = name.toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        MvcResult res = mvc.perform(post("/api/auth/register").with(randomIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD, "displayName", name))))
                .andReturn();
        if (res.getResponse().getStatus() != 201) {
            throw new AssertionError("register failed: " + res.getResponse().getContentAsString());
        }
        JsonNode body = json.readTree(res.getResponse().getContentAsString());
        String token = body.get("accessToken").asText();
        JsonNode workspaces = json.readTree(mvc.perform(get("/api/workspaces").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn().getResponse().getContentAsString());
        return new Session(UUID.fromString(body.at("/user/id").asText()), email, token, refreshCookie(res),
                UUID.fromString(workspaces.get(0).get("id").asText()));
    }

    protected static String refreshCookie(MvcResult res) {
        for (String h : res.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
            if (h.startsWith("devflow_refresh=")) {
                return h.substring("devflow_refresh=".length(), h.indexOf(';'));
            }
        }
        return null;
    }

    protected static Cookie cookie(String value) {
        return new Cookie("devflow_refresh", value);
    }

    protected MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, Session s) {
        return builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + s.token()).with(randomIp());
    }

    protected MockHttpServletRequestBuilder authJson(MockHttpServletRequestBuilder builder, Session s, Object body)
            throws Exception {
        return auth(builder, s).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    protected JsonNode body(MvcResult result) throws Exception {
        String s = result.getResponse().getContentAsString();
        return s.isEmpty() ? json.nullNode() : json.readTree(s);
    }
}
