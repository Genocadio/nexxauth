package com.nexxserve.nexxauth.security.web;

import com.nexxserve.nexxauth.exception.BadRequestException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A client's IP and country rules, stored as comma-separated text. Saving
 * checks every entry ({@link #ipRules}, {@link #countries}) so a typo is a 400,
 * not a rule that silently never matches. Matching ({@link #anyIpMatches})
 * never resolves host names: only literal addresses and ranges count.
 */
public final class NetworkRules {

    /** Most entries one list may hold. */
    public static final int MAX_ENTRIES = 200;

    private static final Pattern SEPARATORS = Pattern.compile("[,\\s]+");
    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");
    /** ISO 3166 codes, plus what geo-IP providers add: XK (Kosovo) and T1 (Tor). */
    private static final Set<String> COUNTRIES = countryCodes();

    private NetworkRules() {
    }

    /**
     * Canonical form of an IP list ({@code 10.0.0.0/8, 2001:db8::/32, 1.2.3.4}),
     * or null when blank.
     *
     * @throws BadRequestException naming the first entry that is not an address or range
     */
    public static String ipRules(String raw, String field) {
        List<String> canonical = new ArrayList<>();
        for (String entry : entries(raw, field)) {
            canonical.add(parse(entry).map(IpRule::toString).orElseThrow(() -> new BadRequestException(
                    field + ": '" + entry + "' is not an IP address or range (e.g. 10.0.0.0/8)")));
        }
        return join(canonical);
    }

    /**
     * Upper-case, de-duplicated country list ({@code RW,KE}), or null when blank.
     *
     * @throws BadRequestException naming the first entry that is not a country code
     */
    public static String countries(String raw, String field) {
        Set<String> codes = new LinkedHashSet<>();
        for (String entry : entries(raw, field)) {
            String code = entry.toUpperCase(Locale.ROOT);
            if (!COUNTRIES.contains(code)) {
                throw new BadRequestException(field + ": '" + entry + "' is not a two-letter country code");
            }
            codes.add(code);
        }
        return join(new ArrayList<>(codes));
    }

    /** The entries of a stored list, as saved. */
    public static List<String> tokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return SEPARATORS.splitAsStream(raw.trim()).filter(token -> !token.isEmpty()).toList();
    }

    /** Whether {@code ip} falls in any rule of {@code rules}; entries that do not parse never match. */
    public static boolean anyIpMatches(String ip, String rules) {
        Optional<InetAddress> address = literal(ip == null ? "" : ip.trim());
        if (address.isEmpty()) {
            return false;
        }
        return tokens(rules).stream()
                .map(NetworkRules::parse)
                .flatMap(Optional::stream)
                .anyMatch(rule -> rule.contains(address.get()));
    }

    /** A stored country list as upper-case codes. */
    public static Set<String> countrySet(String raw) {
        Set<String> codes = new LinkedHashSet<>();
        tokens(raw).forEach(token -> codes.add(token.toUpperCase(Locale.ROOT)));
        return codes;
    }

    private static List<String> entries(String raw, String field) {
        List<String> entries = tokens(raw);
        if (entries.size() > MAX_ENTRIES) {
            throw new BadRequestException(field + ": at most " + MAX_ENTRIES + " entries");
        }
        return entries;
    }

    private static Optional<IpRule> parse(String entry) {
        int slash = entry.indexOf('/');
        Optional<InetAddress> address = literal(slash < 0 ? entry : entry.substring(0, slash));
        if (address.isEmpty()) {
            return Optional.empty();
        }
        int bits = address.get().getAddress().length * 8;
        if (slash < 0) {
            return Optional.of(new IpRule(address.get(), bits));
        }
        String prefix = entry.substring(slash + 1);
        if (!prefix.matches("\\d{1,3}") || Integer.parseInt(prefix) > bits) {
            return Optional.empty();
        }
        return Optional.of(new IpRule(address.get(), Integer.parseInt(prefix)));
    }

    /** An address written as digits, never a host name: nothing here may trigger a DNS lookup. */
    private static Optional<InetAddress> literal(String text) {
        if (!IPV4.matcher(text).matches() && !IPV6.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(InetAddress.getByName(text));
        } catch (UnknownHostException malformed) {
            return Optional.empty();
        }
    }

    private static String join(List<String> entries) {
        return entries.isEmpty() ? null : String.join(",", entries);
    }

    private static Set<String> countryCodes() {
        Set<String> codes = new LinkedHashSet<>(Set.of(Locale.getISOCountries()));
        codes.add("XK");
        codes.add("T1");
        return Set.copyOf(codes);
    }

    /** One address, or a range of {@code prefix} leading bits. */
    private record IpRule(InetAddress network, int prefix) {

        boolean contains(InetAddress address) {
            byte[] a = address.getAddress();
            byte[] n = network.getAddress();
            if (a.length != n.length) {
                return false;
            }
            int full = prefix / 8;
            for (int i = 0; i < full; i++) {
                if (a[i] != n[i]) {
                    return false;
                }
            }
            int rest = prefix % 8;
            int mask = (0xFF << (8 - rest)) & 0xFF;
            return rest == 0 || (a[full] & mask) == (n[full] & mask);
        }

        @Override
        public String toString() {
            String host = network.getHostAddress();
            return prefix == network.getAddress().length * 8 ? host : host + "/" + prefix;
        }
    }
}
