package com.nexxserve.nexxauth.util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Compares client IPs: exactly, or by network (IPv4 /24, IPv6 /64). */
public final class IpNetworks {

    /** Only IP literals are parsed: {@link InetAddress#getByName} must never resolve a host name. */
    private static final Pattern LITERAL = Pattern.compile("^[0-9a-fA-F:.]+$");

    private IpNetworks() {
    }

    public static boolean sameAddress(String a, String b) {
        byte[] x = bytes(a);
        byte[] y = bytes(b);
        return x != null && y != null ? Arrays.equals(x, y) : a != null && a.equals(b);
    }

    /** Same IPv4 /24 or IPv6 /64; an IPv4 and an IPv6 address are never the same network. */
    public static boolean sameNetwork(String a, String b) {
        byte[] x = bytes(a);
        byte[] y = bytes(b);
        if (x == null || y == null || x.length != y.length) {
            return sameAddress(a, b);
        }
        int prefix = x.length == 4 ? 3 : 8;
        return Arrays.equals(x, 0, prefix, y, 0, prefix);
    }

    private static byte[] bytes(String ip) {
        if (ip == null || ip.isBlank() || !LITERAL.matcher(ip.trim()).matches()) {
            return null;
        }
        try {
            byte[] raw = InetAddress.getByName(ip.trim()).getAddress();
            // An IPv4-mapped IPv6 address (::ffff:a.b.c.d) is its IPv4 address.
            if (raw.length == 16 && isMappedV4(raw)) {
                return Arrays.copyOfRange(raw, 12, 16);
            }
            return raw;
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static boolean isMappedV4(byte[] raw) {
        for (int i = 0; i < 10; i++) {
            if (raw[i] != 0) return false;
        }
        return raw[10] == (byte) 0xff && raw[11] == (byte) 0xff;
    }
}
