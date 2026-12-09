package com.devflow.dashboard;

import com.devflow.common.security.CurrentUser;
import com.devflow.dashboard.DashboardService.DashboardDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/workspaces/{workspaceId}/dashboard")
    public DashboardDto get(@PathVariable UUID workspaceId) {
        return dashboard.get(workspaceId, CurrentUser.id());
    }
}
