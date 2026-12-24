package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.exception.BadRequestException;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Rules for organisation webhook receivers. Webhooks are POSTed by this
 * server, so a receiver URL must not let anyone aim it at the server's own
 * network (cloud metadata, databases, internal admin ports).
 */
public final class WebhookUrls {

    private WebhookUrls() {
    }

    /** Checks the URL's form when it is saved. Returns it trimmed. */
    public static String validate(String raw) {
        String url = raw.trim();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Webhook URL is not a valid URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new BadRequestException("Webhook URL must use https");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank() || uri.getUserInfo() != null) {
            throw new BadRequestException("Webhook URL must name a host, without credentials");
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".localhost") || lower.endsWith(".internal")
                || lower.endsWith(".local")) {
            throw new BadRequestException("Webhook URL must be a public address");
        }
        return url;
    }

    /** Checks, just before delivery, that the host resolves only to public
     * addresses (a name saved as public may later point inside). */
    public static boolean resolvesToPublicAddress(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null) return false;
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (!isPublic(address)) return false;
            }
            return true;
        } catch (IllegalArgumentException | UnknownHostException e) {
            return false;
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int first = b[0] & 0xff, second = b[1] & 0xff;
            if (first == 0 || first >= 240) return false;                       // "this" network, reserved
            if (first == 100 && second >= 64 && second <= 127) return false;    // carrier-grade NAT
            if (first == 192 && second == 0 && (b[2] & 0xff) == 0) return false; // IETF protocol assignments
            if (first == 198 && (second == 18 || second == 19)) return false;   // benchmarking
        } else if (b.length == 16) {
            if ((b[0] & 0xfe) == 0xfc) return false;                            // unique local fc00::/7
        }
        return true;
    }
}
