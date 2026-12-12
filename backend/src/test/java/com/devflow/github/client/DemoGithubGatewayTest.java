package com.devflow.github.client;

import com.devflow.github.client.GithubModels.GhIssue;
import com.devflow.github.client.GithubModels.GhPull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DemoGithubGatewayTest {

    private static final String REPO = "devflow-demo/payments-api";
    private final DemoGithubGateway demo = new DemoGithubGateway();

    private List<Integer> pulls(String state) {
        return demo.listPulls(null, REPO, state).stream().map(GhPull::number).toList();
    }

    private List<Integer> issues(String state) {
        return demo.listIssues(null, REPO, state).stream().map(GhIssue::number).toList();
    }

    @Test
    void filtersPullRequestsByStateLikeGithub() {
        assertThat(pulls("open")).containsExactly(42, 41);
        assertThat(pulls("closed")).containsExactly(38); // a merged pull request counts as closed
        assertThat(pulls("all")).containsExactly(42, 41, 38);
    }

    @Test
    void filtersIssuesByStateAndCanBeEmpty() {
        assertThat(issues("open")).containsExactly(17, 12);
        assertThat(issues("closed")).isEmpty();
        assertThat(issues("all")).containsExactly(17, 12);
    }

    @Test
    void treatsAMissingOrUnknownStateAsOpenLikeTheRealClient() {
        assertThat(pulls(null)).containsExactly(42, 41);
        assertThat(pulls("nonsense")).containsExactly(42, 41);
        assertThat(pulls("CLOSED")).containsExactly(38);
    }

    @Test
    void findsSinglePullRequestsWhateverTheirState() {
        assertThat(demo.getPull(null, REPO, 42).state()).isEqualTo("open");
        assertThat(demo.getPull(null, REPO, 38).state()).isEqualTo("merged");
    }
}