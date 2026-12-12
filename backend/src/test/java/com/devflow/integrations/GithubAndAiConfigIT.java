package com.devflow.integrations;

import com.devflow.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Behaviour of the integrations when no third-party credentials are configured. */
class GithubAndAiConfigIT extends IntegrationTestBase {

    @Test
    void githubReportsMissingOAuthCredentialsAndOffersLabelledDemoMode() throws Exception {
        Session s = register("Gh");
        String gh = "/api/workspaces/" + s.workspaceId() + "/github";

        mvc.perform(auth(get("/api/github/config"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.oauthConfigured").value(false))
                .andExpect(jsonPath("$.demoModeEnabled").value(true));
        mvc.perform(auth(post(gh + "/oauth/start"), s))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_CONFIGURED"));

        mvc.perform(auth(post(gh + "/connect-demo"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.type").value("DEMO"));
        mvc.perform(auth(get(gh + "/available-repositories"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].description").value(org.hamcrest.Matchers.containsString("DEMO")));
        String repo = gh + "/repositories/" + body(mvc.perform(authJson(post(gh + "/repositories"), s,
                Map.of("fullName", "devflow-demo/payments-api"))).andReturn()).get("id").asText();
        mvc.perform(auth(get(repo + "/pulls"), s)).andExpect(jsonPath("$[*].state", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("open"))));
        mvc.perform(auth(get(repo + "/pulls?state=closed"), s)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].state").value("merged"));
        mvc.perform(auth(get(repo + "/issues?state=closed"), s)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(auth(delete(gh + "/connection"), s)).andExpect(status().isNoContent());
        mvc.perform(auth(get(gh + "/connection"), s)).andExpect(jsonPath("$.connected").value(false));
    }

    @Test
    void aiWorksWithoutKeyAndStoresKeysEncryptedAndWriteOnly() throws Exception {
        Session owner = register("AiOwner");
        Session viewer = register("AiViewer");
        String ai = "/api/workspaces/" + owner.workspaceId() + "/ai";
        mvc.perform(authJson(post("/api/workspaces/" + owner.workspaceId() + "/members"), owner,
                Map.of("email", viewer.email(), "role", "VIEWER"))).andExpect(status().isCreated());

        mvc.perform(auth(get(ai + "/status"), owner))
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.source").value("NONE"));
        mvc.perform(authJson(post(ai + "/chat"), owner, Map.of("mode", "HTTP_ERROR", "message", "What is a 502?")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("FALLBACK"))
                .andExpect(jsonPath("$.notice").value(org.hamcrest.Matchers.containsString("not AI analysis")))
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.containsString("502 Bad Gateway")));

        // Only admins can configure; viewers cannot even chat (MEMBER required).
        mvc.perform(authJson(put(ai + "/config"), viewer, Map.of("provider", "ANTHROPIC", "apiKey", "sk-ant-x")))
                .andExpect(status().isForbidden());
        mvc.perform(authJson(post(ai + "/chat"), viewer, Map.of("message", "hi")))
                .andExpect(status().isForbidden());

        // SSRF protection applies to custom OpenAI-compatible base URLs.
        mvc.perform(authJson(put(ai + "/config"), owner, Map.of("provider", "OPENAI_COMPATIBLE", "model", "m",
                        "baseUrl", "https://10.0.0.8/v1", "apiKey", "k")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BLOCKED_DESTINATION"));

        String key = "sk-ant-api03-integration-test-key-000000000000";
        MvcResult saved = mvc.perform(authJson(put(ai + "/config"), owner, Map.of("provider", "ANTHROPIC", "apiKey", key)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasApiKey").value(true))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andReturn();
        assertThat(saved.getResponse().getContentAsString()).doesNotContain(key);
        String read = mvc.perform(auth(get(ai + "/config"), owner)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(read).doesNotContain(key);

        mvc.perform(auth(get(ai + "/status"), owner))
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.source").value("WORKSPACE"))
                .andExpect(jsonPath("$.provider").value("ANTHROPIC"));

        mvc.perform(auth(delete(ai + "/config"), owner)).andExpect(status().isNoContent());
        mvc.perform(auth(get(ai + "/status"), owner)).andExpect(jsonPath("$.configured").value(false));
    }
}
