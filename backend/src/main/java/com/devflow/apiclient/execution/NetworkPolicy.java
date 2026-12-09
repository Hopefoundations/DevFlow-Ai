package com.devflow.apiclient.execution;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * Decides which network destinations the server is allowed to contact on a user's behalf.
 *
 * <p>This is the core of SSRF (Server-Side Request Forgery) protection: without it, a user could
 * make our backend call http://localhost:8080/actuator, http://169.254.169.254/ (cloud metadata
 * credentials!) or databases on the private network. We block every loopback, private, link-local,
 * carrier-grade NAT, multicast, reserved and documentation range for IPv4 and IPv6, including
 * IPv4 addresses embedded in IPv6 (mapped, NAT64, 6to4).
 */
public final class NetworkPolicy {

    private static final Set<String> BLOCKED_HOSTNAMES = Set.of(
            "localhost", "metadata", "metadata.google.internal", "instance-data", "kubernetes.default",
            "kubernetes.default.svc", "host.docker.internal", "gateway.docker.internal");

    private static final Set<String> BLOCKED_SUFFIXES = Set.of(
            ".localhost", ".local", ".internal", ".localdomain", ".home.arpa", ".svc", ".cluster.local");

    private NetworkPolicy() {
    }

    public static boolean isBlockedHostname(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        if (BLOCKED_HOSTNAMES.contains(h)) {
            return true;
        }
        for (String suffix : BLOCKED_SUFFIXES) {
            if (h.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            return isBlockedIpv4(b);
        }
        if (address instanceof Inet6Address) {
            return isBlockedIpv6(b);
        }
        return true; // unknown address family: refuse
    }

    private static boolean isBlockedIpv4(byte[] b) {
        int o0 = b[0] & 0xFF;
        int o1 = b[1] & 0xFF;
        int o2 = b[2] & 0xFF;
        return o0 == 0                                   // 0.0.0.0/8 "this network"
                || o0 == 10                              // 10.0.0.0/8 private
                || o0 == 127                             // loopback
                || (o0 == 100 && o1 >= 64 && o1 <= 127)  // 100.64.0.0/10 carrier-grade NAT
                || (o0 == 169 && o1 == 254)              // link-local incl. 169.254.169.254 metadata
                || (o0 == 172 && o1 >= 16 && o1 <= 31)   // 172.16.0.0/12 private
                || (o0 == 192 && o1 == 0 && o2 == 0)     // 192.0.0.0/24 IETF protocol assignments
                || (o0 == 192 && o1 == 0 && o2 == 2)     // TEST-NET-1
                || (o0 == 192 && o1 == 88 && o2 == 99)   // 6to4 relay anycast
                || (o0 == 192 && o1 == 168)              // 192.168.0.0/16 private
                || (o0 == 198 && (o1 == 18 || o1 == 19)) // benchmarking
                || (o0 == 198 && o1 == 51 && o2 == 100)  // TEST-NET-2
                || (o0 == 203 && o1 == 0 && o2 == 113)   // TEST-NET-3
                || o0 >= 224;                            // multicast, reserved, broadcast
    }

    private static boolean isBlockedIpv6(byte[] b) {
        int first = b[0] & 0xFF;
        if ((first & 0xFE) == 0xFC) {           // fc00::/7 unique local
            return true;
        }
        if (first == 0xFE && (b[1] & 0xC0) == 0x80) { // fe80::/10 link-local
            return true;
        }
        if (first == 0xFE && (b[1] & 0xC0) == 0xC0) { // fec0::/10 deprecated site-local
            return true;
        }
        if (first == 0xFF) {                    // multicast
            return true;
        }
        // IPv4-mapped (::ffff:a.b.c.d) and IPv4-compatible (::a.b.c.d)
        boolean firstTenZero = true;
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                firstTenZero = false;
                break;
            }
        }
        if (firstTenZero && (((b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF) || (b[10] == 0 && b[11] == 0))) {
            return isBlockedIpv4(new byte[]{b[12], b[13], b[14], b[15]});
        }
        // NAT64 64:ff9b::/96
        if ((b[0] & 0xFF) == 0x00 && (b[1] & 0xFF) == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B) {
            return isBlockedIpv4(new byte[]{b[12], b[13], b[14], b[15]});
        }
        // 6to4 2002::/16 embeds an IPv4 address in bytes 2-5
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x02) {
            return isBlockedIpv4(new byte[]{b[2], b[3], b[4], b[5]});
        }
        // Teredo 2001:0000::/32 and documentation 2001:db8::/32
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01) {
            int b2 = b[2] & 0xFF;
            int b3 = b[3] & 0xFF;
            return (b2 == 0 && b3 == 0) || (b2 == 0x0D && b3 == 0xB8);
        }
        return false;
    }

    /** Resolves a host and throws if it, or any address it resolves to, is not allowed. */
    public static InetAddress[] resolveAllowed(String host, boolean allowPrivate) throws UnknownHostException {
        if (!allowPrivate && isBlockedHostname(host)) {
            throw new BlockedDestinationException(host);
        }
        InetAddress[] addresses = InetAddress.getAllByName(host);
        if (!allowPrivate) {
            for (InetAddress a : addresses) {
                if (isBlockedAddress(a)) {
                    throw new BlockedDestinationException(host);
                }
            }
        }
        return addresses;
    }

    /** Thrown (as an UnknownHostException so HTTP clients surface it naturally) for forbidden destinations. */
    public static final class BlockedDestinationException extends UnknownHostException {
        public BlockedDestinationException(String host) {
            super("Blocked destination: " + host + " is a private, loopback, link-local or otherwise reserved address");
        }
    }
}
