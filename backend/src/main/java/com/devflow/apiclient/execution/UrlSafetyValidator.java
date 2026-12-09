package com.devflow.apiclient.execution;

import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Validates a user-supplied URL before any network call: scheme, host, credentials and destination.
 * Validation happens again at connect time inside {@link SafeDnsResolver} (covers redirects and DNS
 * rebinding), so this first check mainly provides clear error messages.
 */
@Component
public class UrlSafetyValidator {

    private final boolean allowPrivate;

    @org.springframework.beans.factory.annotation.Autowired
    public UrlSafetyValidator(DevFlowProperties properties) {
        this(properties.httpClient().allowPrivateNetworks());
    }

    public UrlSafetyValidator(boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
    }

    public URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw ApiException.badRequest("URL is required");
        }
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException e) {
            throw ApiException.badRequest("Invalid URL: " + e.getReason());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw ApiException.badRequest("Only http:// and https:// URLs are supported");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw ApiException.badRequest("URL must include a valid host name");
        }
        if (uri.getRawUserInfo() != null) {
            throw ApiException.badRequest("Credentials in the URL are not allowed; use an Authorization header instead");
        }
        int port = uri.getPort();
        if (port == 0 || port > 65535) {
            throw ApiException.badRequest("Invalid port");
        }
        String bareHost = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        try {
            NetworkPolicy.resolveAllowed(bareHost, allowPrivate);
        } catch (NetworkPolicy.BlockedDestinationException e) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "BLOCKED_DESTINATION",
                    "This destination is blocked for security reasons (localhost, private networks and cloud metadata "
                            + "endpoints cannot be called from DevFlow).");
        } catch (UnknownHostException e) {
            // Unresolvable hosts are reported as a normal execution failure later, not a validation error.
        }
        return uri;
    }

    public boolean isAllowPrivate() {
        return allowPrivate;
    }
}
