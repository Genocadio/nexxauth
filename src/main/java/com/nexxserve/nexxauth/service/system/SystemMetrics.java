package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.dto.response.SystemClientSummary;
import com.nexxserve.nexxauth.dto.response.SystemOrganisationSummary;
import com.nexxserve.nexxauth.dto.response.SystemPlatformMember;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.Role;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Read-only counts and listings across every platform, for the system owner. */
@Component
public class SystemMetrics {

    /** Size of each platform: organisations, members, live organisation users, clients. */
    public record PlatformCounts(Long id, String slug, String name, Instant createdAt, long organisations,
                                 long members, long organisationUsers, long clients) {
    }

    private static final String PLATFORM_COUNTS = """
            select p.id, p.slug, p.name, p.created_at,
              (select count(*) from organisations o where o.platform_id = p.id) as orgs,
              (select count(*) from platform_memberships m where m.platform_id = p.id) as members,
              (select count(*) from organisation_users u join organisations o on o.id = u.organisation_id
                 where o.platform_id = p.id and u.deleted_at is null) as users,
              (select count(*) from organisation_clients c join organisations o on o.id = c.organisation_id
                 where o.platform_id = p.id) as clients
            from platforms p""";

    private final JdbcTemplate jdbc;

    public SystemMetrics(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Tables whose rows may be counted; names are never taken from a request. */
    private static final java.util.Set<String> COUNTABLE = java.util.Set.of(
            "platforms", "organisations", "platform_users", "organisation_clients");
    private static final java.util.Set<String> WITH_STATUS = java.util.Set.of("notification_deliveries", "payments");

    public long count(String table) {
        if (!COUNTABLE.contains(table)) {
            throw new IllegalArgumentException("Not a countable table: " + table);
        }
        Long n = jdbc.queryForObject("select count(*) from " + table, Long.class);
        return n == null ? 0 : n;
    }

    public long liveOrganisationUsers() {
        Long n = jdbc.queryForObject("select count(*) from organisation_users where deleted_at is null", Long.class);
        return n == null ? 0 : n;
    }

    /** Rows of {@code table} created since {@code since}, by status. */
    public Map<String, Long> byStatusSince(String table, Instant since) {
        if (!WITH_STATUS.contains(table)) {
            throw new IllegalArgumentException("Not a table with a status: " + table);
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("select status, count(*) as n from " + table + " where created_at >= ? group by status",
                rs -> {
                    counts.put(rs.getString("status"), rs.getLong("n"));
                }, Timestamp.from(since));
        return counts;
    }

    public List<PlatformCounts> platforms() {
        return jdbc.query(PLATFORM_COUNTS + " order by p.created_at desc", (rs, i) -> counts(rs));
    }

    public PlatformCounts platform(Long platformId) {
        return jdbc.queryForObject(PLATFORM_COUNTS + " where p.id = ?", (rs, i) -> counts(rs), platformId);
    }

    public List<SystemPlatformMember> members(Long platformId) {
        return jdbc.query("""
                select u.id, u.email, u.first_name, u.last_name, u.enabled, u.two_factor_enabled, m.role,
                       a.enabled_at is not null as authenticator
                from platform_memberships m join platform_users u on u.id = m.platform_user_id
                left join platform_user_authenticators a on a.platform_user_id = u.id
                where m.platform_id = ? order by u.email""", (rs, i) -> new SystemPlatformMember(
                rs.getLong("id"), rs.getString("email"), rs.getString("first_name"), rs.getString("last_name"),
                Role.valueOf(rs.getString("role")), rs.getBoolean("enabled"),
                rs.getBoolean("authenticator") ? SystemPlatformMember.TwoStep.AUTHENTICATOR
                        : rs.getBoolean("two_factor_enabled") ? SystemPlatformMember.TwoStep.EMAIL
                        : SystemPlatformMember.TwoStep.NONE), platformId);
    }

    public List<SystemOrganisationSummary> organisations(Long platformId) {
        Map<Long, List<SystemClientSummary>> clients = jdbc.query("""
                select c.id, c.organisation_id, c.name, c.client_type, c.enabled
                from organisation_clients c join organisations o on o.id = c.organisation_id
                where o.platform_id = ? order by c.name""", (rs, i) -> Map.entry(rs.getLong("organisation_id"),
                new SystemClientSummary(rs.getLong("id"), rs.getString("name"),
                        ClientType.valueOf(rs.getString("client_type")), rs.getBoolean("enabled"))), platformId)
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey, LinkedHashMap::new,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return jdbc.query("""
                select o.id, o.slug, o.name,
                  (select count(*) from organisation_users u where u.organisation_id = o.id and u.deleted_at is null)
                    as users
                from organisations o where o.platform_id = ? order by o.name""",
                (rs, i) -> new SystemOrganisationSummary(rs.getLong("id"), rs.getString("slug"),
                        rs.getString("name"), rs.getLong("users"),
                        clients.getOrDefault(rs.getLong("id"), List.of())), platformId);
    }

    private static PlatformCounts counts(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp created = rs.getTimestamp("created_at");
        return new PlatformCounts(rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                created == null ? null : created.toInstant(), rs.getLong("orgs"), rs.getLong("members"),
                rs.getLong("users"), rs.getLong("clients"));
    }
}
