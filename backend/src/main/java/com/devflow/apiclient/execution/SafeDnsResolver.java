package com.devflow.apiclient.execution;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * DNS resolver plugged into the HTTP client's connection manager. Because the client connects
 * only to addresses returned here, a hostname that later re-resolves to 127.0.0.1 (DNS rebinding)
 * or a redirect to an internal address is still blocked at connection time.
 */
public class SafeDnsResolver implements DnsResolver {

    private final boolean allowPrivate;

    public SafeDnsResolver(boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        return NetworkPolicy.resolveAllowed(bare, allowPrivate);
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        return SystemDefaultDnsResolver.INSTANCE.resolveCanonicalHostname(host);
    }
}
