package com.forgeai.identity.notification;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * Strict SSRF guard for outbound webhooks and ChatOps integrations.
 * Rejects localhost, private RFC1918 networks, link-local / cloud metadata (169.254.169.254),
 * multicast, loopback, CGNAT, and non-HTTP/HTTPS schemes.
 */
public final class SsrfUrlValidator {

    private static final Set<String> BLOCKED_HOSTNAMES = Set.of(
            "localhost",
            "metadata.google.internal",
            "metadata",
            "instance-data"
    );

    @FunctionalInterface
    public interface DnsResolver {
        InetAddress[] resolveAll(String host) throws UnknownHostException;
    }

    private SsrfUrlValidator() {
    }

    public static URI validateExternalWebhookUrl(String rawUrl) {
        return validateExternalWebhookUrl(rawUrl, InetAddress::getAllByName);
    }

    public static URI validateExternalWebhookUrl(String rawUrl, DnsResolver resolver) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Malformed webhook URL");
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("Webhook URL scheme must be HTTP or HTTPS");
        }
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isBlank()) {
            throw new IllegalArgumentException("Webhook URL must not contain userinfo credentials");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must contain a valid hostname");
        }
        String normalizedHost = host.trim().toLowerCase(Locale.ROOT);
        if (normalizedHost.startsWith("[") && normalizedHost.endsWith("]")) {
            normalizedHost = normalizedHost.substring(1, normalizedHost.length() - 1);
        }
        if (BLOCKED_HOSTNAMES.contains(normalizedHost)
                || normalizedHost.endsWith(".local")
                || normalizedHost.endsWith(".internal")
                || normalizedHost.endsWith(".localhost")) {
            throw new IllegalArgumentException("Blocked internal webhook target host: " + host);
        }

        InetAddress[] addresses;
        try {
            addresses = resolver.resolveAll(normalizedHost);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Unable to resolve webhook hostname: " + host);
        }
        if (addresses == null || addresses.length == 0) {
            throw new IllegalArgumentException("Webhook hostname resolved to no addresses");
        }

        for (InetAddress addr : addresses) {
            if (isBlockedAddress(addr)) {
                throw new IllegalArgumentException("Webhook target resolves to a blocked private/internal IP range");
            }
        }
        return uri;
    }

    public static boolean isBlockedAddress(InetAddress addr) {
        if (addr == null) {
            return true;
        }
        if (addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }

        byte[] raw = addr.getAddress();
        if (addr instanceof Inet4Address && raw.length == 4) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // 0.0.0.0/8, 127.0.0.0/8, 10.0.0.0/8, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16
            if (b0 == 0 || b0 == 127 || b0 == 10) return true;
            if (b0 == 169 && b1 == 254) return true;
            if (b0 == 172 && b1 >= 16 && b1 <= 31) return true;
            if (b0 == 192 && b1 == 168) return true;
            // 100.64.0.0/10 carrier-grade NAT / shared address space
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
            // 192.0.0.0/24, 192.0.2.0/24, 198.18.0.0/15, 224.0.0.0/4+
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
            if (b0 >= 224) return true;
        } else if (addr instanceof Inet6Address && raw.length == 16) {
            int first = raw[0] & 0xFF;
            // Unique local IPv6 fc00::/7
            if ((first & 0xFE) == 0xFC) return true;
            // IPv4-mapped IPv6 ::ffff:0:0/96
            boolean ipv4Mapped = true;
            for (int i = 0; i < 10; i++) {
                if (raw[i] != 0) {
                    ipv4Mapped = false;
                    break;
                }
            }
            if (ipv4Mapped && (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF) {
                try {
                    InetAddress v4 = InetAddress.getByAddress(new byte[]{raw[12], raw[13], raw[14], raw[15]});
                    return isBlockedAddress(v4);
                } catch (Exception ignored) {
                    return true;
                }
            }
        }
        return false;
    }
}
