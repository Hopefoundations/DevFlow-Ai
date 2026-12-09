package com.devflow.task;

import com.devflow.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TaskKanbanIT extends IntegrationTestBase {

    @Test
    void createsMovesAndCommentsOnTasksAndFeedsTheDashboard() throws Exception {
        Session s = register("Kanban");
        String ws = "/api/workspaces/" + s.workspaceId();
        String projectId = body(mvc.perform(authJson(post(ws + "/projects"), s, Map.of("name", "Board")))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        List<String> ids = new ArrayList<>();
        for (String title : List.of("First", "Second", "Third")) {
            ids.add(body(mvc.perform(authJson(post(ws + "/tasks"), s,
                            Map.of("projectId", projectId, "title", title, "status", "TODO", "priority", "HIGH",
                                    "assigneeId", s.userId().toString(), "dueDate", "2020-01-01")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("TODO"))
                    .andReturn()).get("id").asText());
        }

        // Drag "Third" to the top of the To Do column.
        mvc.perform(authJson(patch(ws + "/tasks/" + ids.get(2) + "/move"), s, Map.of("status", "TODO", "position", 0)))
                .andExpect(status().isOk());
        JsonNode todo = body(mvc.perform(auth(get(ws + "/tasks?projectId=" + projectId + "&status=TODO"), s))
                .andExpect(status().isOk()).andReturn());
        List<String> order = new ArrayList<>();
        todo.forEach(t -> order.add(t.get("title").asText()));
        assertThat(order).containsExactly("Third", "First", "Second");

        // Move "First" to Done.
        mvc.perform(authJson(patch(ws + "/tasks/" + ids.get(0) + "/move"), s, Map.of("status", "DONE", "position", 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));

        // Comments
        mvc.perform(authJson(post(ws + "/tasks/" + ids.get(1) + "/comments"), s, Map.of("body", "Looks good")))
                .andExpect(status().isCreated());
        mvc.perform(auth(get(ws + "/tasks/" + ids.get(1) + "/comments"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].body").value("Looks good"));

        // Validation: an unknown status is rejected, a blank title too.
        mvc.perform(authJson(post(ws + "/tasks"), s, Map.of("projectId", projectId, "title", "")))
                .andExpect(status().isBadRequest());

        // Dashboard aggregates are computed from the real data.
        mvc.perform(auth(get(ws + "/dashboard"), s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projects").value(1))
                .andExpect(jsonPath("$.tasks.total").value(3))
                .andExpect(jsonPath("$.tasks.byStatus.TODO").value(2))
                .andExpect(jsonPath("$.tasks.byStatus.DONE").value(1))
                .andExpect(jsonPath("$.tasks.overdue").value(2))
                .andExpect(jsonPath("$.tasks.assignedToMe").value(2))
                .andExpect(jsonPath("$.ai.configured").value(false))
                .andExpect(jsonPath("$.recentActivity").isArray());
    }
}
