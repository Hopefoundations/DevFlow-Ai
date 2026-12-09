package com.devflow.apiclient;

import com.devflow.support.IntegrationTestBase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** With default settings the API Workspace must refuse internal destinations. */
class SsrfProtectionIT extends IntegrationTestBase {

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:8080/actuator/health", "http://localhost:5432",
            "http://169.254.169.254/latest/meta-data/", "http://10.0.0.5/", "http://[::1]/", "http://metadata.google.internal/"})
    void blocksInternalDestinations(String url) throws Exception {
        Session s = register("Ssrf");
        mvc.perform(authJson(post("/api/workspaces/" + s.workspaceId() + "/api-execute"), s, Map.of("method", "GET", "url", url)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BLOCKED_DESTINATION"));
    }
}
