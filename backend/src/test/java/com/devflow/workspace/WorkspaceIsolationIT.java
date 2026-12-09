package com.devflow.workspace;

import com.devflow.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One workspace's data must never be visible to, or changeable by, users outside it. */
class WorkspaceIsolationIT extends IntegrationTestBase {

    @Test
    void outsidersSeeNothingAndRolesAreEnforced() throws Exception {
        Session alice = register("Alice");
        Session bob = register("Bob");
        String ws = "/api/workspaces/" + alice.workspaceId();

        String projectId = body(mvc.perform(authJson(post(ws + "/projects"), alice, Map.of("name", "Secret project")))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String taskId = body(mvc.perform(authJson(post(ws + "/tasks"), alice,
                        Map.of("projectId", projectId, "title", "Hidden task")))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        // Bob is not a member: everything is 404, so he can't even confirm the workspace exists.
        mvc.perform(auth(get(ws), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(get(ws + "/projects"), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(get(ws + "/tasks/" + taskId), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(get(ws + "/dashboard"), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(get(ws + "/monitoring/logs"), bob)).andExpect(status().isNotFound());
        mvc.perform(authJson(post(ws + "/tasks"), bob, Map.of("projectId", projectId, "title", "x")))
                .andExpect(status().isNotFound());

        // IDs from another workspace don't resolve inside Bob's own workspace either.
        mvc.perform(auth(get("/api/workspaces/" + bob.workspaceId() + "/tasks/" + taskId), bob))
                .andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/workspaces/" + bob.workspaceId() + "/projects/" + projectId), bob))
                .andExpect(status().isNotFound());

        // Invited as VIEWER: can read, cannot write.
        String memberId = body(mvc.perform(authJson(post(ws + "/members"), alice,
                        Map.of("email", bob.email(), "role", "VIEWER")))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mvc.perform(auth(get(ws + "/projects"), bob)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Secret project"));
        mvc.perform(authJson(post(ws + "/projects"), bob, Map.of("name", "Bob's project")))
                .andExpect(status().isForbidden());

        // Promoted to MEMBER: can create, but still cannot delete the workspace or manage members.
        mvc.perform(authJson(patch(ws + "/members/" + memberId), alice, Map.of("role", "MEMBER")))
                .andExpect(status().isOk());
        mvc.perform(authJson(post(ws + "/projects"), bob, Map.of("name", "Bob's project")))
                .andExpect(status().isCreated());
        mvc.perform(auth(delete(ws), bob)).andExpect(status().isForbidden());
        mvc.perform(authJson(post(ws + "/members"), bob, Map.of("email", alice.email(), "role", "ADMIN")))
                .andExpect(status().isForbidden());

        // Nobody can grant OWNER through the members API.
        mvc.perform(authJson(patch(ws + "/members/" + memberId), alice, Map.of("role", "OWNER")))
                .andExpect(status().isBadRequest());
    }
}
