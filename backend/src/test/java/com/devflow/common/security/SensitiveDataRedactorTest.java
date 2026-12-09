package com.devflow.common.security;

import org.junit.jupiter.api.Test;

import static com.devflow.common.security.SensitiveDataRedactor.REDACTED;
import static org.assertj.core.api.Assertions.assertThat;

class SensitiveDataRedactorTest {

    @Test
    void redactsSensitiveHeadersOnly() {
        assertThat(SensitiveDataRedactor.redactHeaderValue("Authorization", "Bearer abc")).isEqualTo(REDACTED);
        assertThat(SensitiveDataRedactor.redactHeaderValue("X-API-Key", "k")).isEqualTo(REDACTED);
        assertThat(SensitiveDataRedactor.redactHeaderValue("Cookie", "a=b")).isEqualTo(REDACTED);
        assertThat(SensitiveDataRedactor.redactHeaderValue("Content-Type", "application/json")).isEqualTo("application/json");
    }

    @Test
    void redactsKnownTokenFormats() {
        String text = """
                Authorization: Bearer abcdefghijklmnop.qrstuv
                anthropic key sk-ant-api03-AAAAAAAAAAAAAAAAAAAAAAAA
                github ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZ012345
                aws AKIAABCDEFGHIJKLMNOP
                jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U
                """;
        String out = SensitiveDataRedactor.redactText(text);

        assertThat(out).doesNotContain("abcdefghijklmnop", "sk-ant-api03", "ghp_ABCDEF", "AKIAABCDEFGHIJKLMNOP", "eyJhbGci");
    }

    @Test
    void redactsSensitiveJsonFieldsAndKeyValuePairs() {
        String json = "{\"username\":\"alice\",\"password\":\"hunter2\",\"api_key\":\"xyz\",\"count\":3}";
        String out = SensitiveDataRedactor.redactText(json);
        assertThat(out).contains("\"username\":\"alice\"", "\"password\":\"" + REDACTED + "\"", "\"count\":3")
                .doesNotContain("hunter2", "xyz");

        String query = "GET /search?q=books&access_token=s3cr3t&page=2";
        assertThat(SensitiveDataRedactor.redactText(query))
                .contains("q=books", "page=2", "access_token=" + REDACTED).doesNotContain("s3cr3t");
    }

    @Test
    void redactsPrivateKeys() {
        String pem = "-----BEGIN RSA PRIVATE KEY-----\nMIIEow\n-----END RSA PRIVATE KEY-----";
        assertThat(SensitiveDataRedactor.redactText(pem)).isEqualTo(REDACTED);
    }

    @Test
    void leavesOrdinaryTextAlone() {
        String text = "java.lang.NullPointerException at com.acme.Foo.bar(Foo.java:12) status=500";
        assertThat(SensitiveDataRedactor.redactText(text)).isEqualTo(text);
        assertThat(SensitiveDataRedactor.redactText(null)).isNull();
    }
}
