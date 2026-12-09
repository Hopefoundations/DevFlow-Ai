package com.devflow.apiclient.execution;

import com.devflow.common.error.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SSRF protection: these addresses must never be reachable from the API Workspace. */
class NetworkPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "127.0.0.1", "127.1.2.3", "0.0.0.0", "10.0.0.5", "172.16.0.1", "172.31.255.255", "192.168.1.1",
            "169.254.169.254", "100.64.0.1", "224.0.0.1", "255.255.255.255", "192.0.0.1",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1",
            "::ffff:127.0.0.1", "::ffff:169.254.169.254", "::ffff:10.0.0.1",
            "64:ff9b::a9fe:a9fe",   // NAT64 of 169.254.169.254
            "2002:7f00:0001::",     // 6to4 of 127.0.0.1
            "2001:0000::1",         // Teredo
    })
    void blocksPrivateAndReservedAddresses(String ip) throws Exception {
        assertThat(NetworkPolicy.isBlockedAddress(InetAddress.getByName(ip))).as(ip).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "1.1.1.1", "140.82.112.3", "172.32.0.1", "100.128.0.1",
            "2606:4700:4700::1111", "2002:0808:0808::"})
    void allowsPublicAddresses(String ip) throws Exception {
        assertThat(NetworkPolicy.isBlockedAddress(InetAddress.getByName(ip))).as(ip).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost", "LOCALHOST.", "api.localhost", "printer.local", "metadata.google.internal",
            "db.internal", "kubernetes.default.svc", "host.docker.internal"})
    void blocksInternalHostnames(String host) {
        assertThat(NetworkPolicy.isBlockedHostname(host)).as(host).isTrue();
    }

    @Test
    void allowsNormalHostnames() {
        assertThat(NetworkPolicy.isBlockedHostname("api.github.com")).isFalse();
        assertThat(NetworkPolicy.isBlockedHostname("localhost.example.com")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1/", "http://169.254.169.254/latest/meta-data/", "http://[::1]:8080/",
            "http://10.1.2.3", "http://localhost:5432", "https://[::ffff:7f00:1]/"})
    void validatorRejectsBlockedDestinations(String url) {
        UrlSafetyValidator validator = new UrlSafetyValidator(false);
        assertThatThrownBy(() -> validator.validate(url))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("BLOCKED_DESTINATION");
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "ftp://example.com", "gopher://x", "http://user:pass@example.com", "http:///nohost", ""})
    void validatorRejectsUnsupportedUrls(String url) {
        UrlSafetyValidator validator = new UrlSafetyValidator(false);
        assertThatThrownBy(() -> validator.validate(url))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void validatorAllowsPublicIpAndPrivateWhenExplicitlyEnabled() {
        assertThat(new UrlSafetyValidator(false).validate("https://8.8.8.8/dns").getHost()).isEqualTo("8.8.8.8");
        assertThat(new UrlSafetyValidator(true).validate("http://127.0.0.1:9000/x").getPort()).isEqualTo(9000);
    }
}
