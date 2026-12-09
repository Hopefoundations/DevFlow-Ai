package com.devflow.ai.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FallbackExplainerTest {

    private final FallbackExplainer explainer = new FallbackExplainer();

    @Test
    void explainsStatusCodes() {
        assertThat(explainer.explain("I keep getting a 429 from the API")).contains("429 Too Many Requests", "Retry-After");
        assertThat(explainer.explain("HTTP 404")).contains("404 Not Found");
    }

    @Test
    void recognisesErrorPatterns() {
        assertThat(explainer.explain("java.lang.NullPointerException at Foo.bar")).contains("NullPointerException");
        assertThat(explainer.explain("connect ECONNREFUSED 10.0.0.1:443")).contains("Connection refused");
        assertThat(explainer.explain("PKIX path building failed")).contains("TLS");
    }

    @Test
    void fallsBackToGeneralChecklist() {
        assertThat(explainer.explain("something odd happened")).contains("General debugging checklist");
        assertThat(explainer.explain(null)).contains("General debugging checklist");
    }
}
