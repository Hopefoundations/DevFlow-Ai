package com.devflow.apiclient.execution;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class VariableResolverTest {

    @Test
    void replacesKnownVariablesAndReportsUnknownOnes() {
        Set<String> unresolved = new LinkedHashSet<>();
        String out = VariableResolver.resolve("{{baseUrl}}/users/{{ userId }}?k={{missing}}",
                Map.of("baseUrl", "https://api.example.com", "userId", "42"), unresolved);

        assertThat(out).isEqualTo("https://api.example.com/users/42?k={{missing}}");
        assertThat(unresolved).containsExactly("missing");
    }

    @Test
    void treatsReplacementValuesLiterally() {
        String out = VariableResolver.resolve("{{v}}", Map.of("v", "$1 \\ {{other}}"), new LinkedHashSet<>());
        assertThat(out).isEqualTo("$1 \\ {{other}}");
    }

    @Test
    void handlesNullAndTextWithoutVariables() {
        assertThat(VariableResolver.resolve(null, Map.of(), new LinkedHashSet<>())).isNull();
        assertThat(VariableResolver.resolve("plain", Map.of(), new LinkedHashSet<>())).isEqualTo("plain");
    }
}
