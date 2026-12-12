package com.devflow.apiclient.execution;

import com.devflow.common.error.ApiException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void namesEveryUndefinedVariableInAUrl() {
        Map<String, String> vars = Map.of("host", "api.example.com");
        assertThat(VariableResolver.resolveUrl("https://{{host}}/v1", vars)).isEqualTo("https://api.example.com/v1");

        assertThatThrownBy(() -> VariableResolver.resolveUrl("https://{{host}}/{{version}}", vars))
                .isInstanceOf(ApiException.class)
                .hasMessage("Undefined variable in the URL: {{version}}. Select an environment where it is defined and switched on.");
        assertThatThrownBy(() -> VariableResolver.resolveUrl("{{base}}/{{ version }}?again={{base}}", vars))
                .isInstanceOf(ApiException.class)
                .hasMessage("Undefined variables in the URL: {{base}}, {{version}}. Select an environment where they are defined and switched on.");
    }

    @Test
    void handlesNullAndTextWithoutVariables() {
        assertThat(VariableResolver.resolve(null, Map.of(), new LinkedHashSet<>())).isNull();
        assertThat(VariableResolver.resolve("plain", Map.of(), new LinkedHashSet<>())).isEqualTo("plain");
    }
}
