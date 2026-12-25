package com.nexxserve.nexxauth.security;

import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.entity.Role;

import java.util.Set;

/**
 * Principal attached to the {@code SecurityContext} for platform-token
 * requests. Built by {@link JwtAuthenticationFilter} from the freshly loaded
 * account and its membership in the platform the request is about (the
 * {@code /{slug}} the path starts with), so disabling, removal and role
 * changes take effect immediately. {@code role} and {@code platformId} are
 * {@code null} when the path names no platform the account belongs to. Also an
 * {@link OrgActor}: org endpoints accept platform tokens with their current
 * membership-based behaviour.
 */
public record AuthenticatedUser(Long id, String email, Role role, Long platformId) implements OrgActor {

    @Override
    public String auditName() {
        return email;
    }


    @Override
    public Long platformId() {
        return platformId;
    }

    /** Always a platform account, whether or not this request's path names
     * one of its platforms. */
    @Override
    public boolean isPlatformUser() {
        return true;
    }

    @Override
    public Role platformRole() {
        return role;
    }

    @Override
    public Long organisationId() {
        return null;
    }

    @Override
    public Set<Permission> permissions() {
        return Set.of();
    }
}
