package com.nexxserve.nexxauth.security.client;

import com.nexxserve.nexxauth.entity.OrganisationClientLink;
import com.nexxserve.nexxauth.repository.OrganisationClientLinkRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Short-lived Caffeine cache for {@code X-Client-Id → OrganisationClient}
 * lookups. Both {@link OrganisationIdFilter} (URL rewriting) and
 * {@link ClientTokenFilter} (auth enforcement) need the same client entity
 * on every request that carries an {@code X-Client-Id}. Without this cache
 * each request hits the database twice for the same row.
 * <p>
 * A 30-second TTL keeps the cache fresh enough for client config changes
 * (enable/disable, token rotation) while eliminating the redundant query
 * on every request. The cache is small (max 500 entries) because the
 * number of active clients is bounded by design.
 */
@Component
public class ClientCache {

    /** Null-safe cache: absent keys return Optional.empty (cached as misses). */
    private final Cache<String, Optional<OrganisationClient>> cache = Caffeine.newBuilder()
            .expireAfterWrite(30, TimeUnit.SECONDS)
            .maximumSize(500)
            .build();

    /** Links (origins) per client id, so CORS checks need no query per request. */
    private final Cache<Long, List<OrganisationClientLink>> links =
            Caffeine.newBuilder()
                    .expireAfterWrite(30, TimeUnit.SECONDS)
                    .maximumSize(2_000)
                    .build();

    /** Lower-cased origins any enabled client allows CORS from (one entry).
     * Answers anonymous preflights, which used to load every client and its
     * links from the database on each request. */
    private final Cache<String, Set<String>> corsOrigins = Caffeine.newBuilder()
            .expireAfterWrite(30, TimeUnit.SECONDS)
            .maximumSize(1)
            .build();

    private final OrganisationClientRepository clientRepository;
    private final OrganisationClientLinkRepository linkRepository;

    public ClientCache(OrganisationClientRepository clientRepository,
                       OrganisationClientLinkRepository linkRepository) {
        this.clientRepository = clientRepository;
        this.linkRepository = linkRepository;
    }

    public List<OrganisationClientLink> linksOf(Long clientId) {
        return links.get(clientId, id -> List.copyOf(linkRepository.findByClientIdOrderByIdAsc(id)));
    }

    /** True when any enabled client has a CORS link for {@code origin}. */
    public boolean anyClientAllowsCorsFrom(String origin) {
        return corsOrigins.get("all", ignored -> {
            Set<String> origins = new HashSet<>();
            for (OrganisationClient client : clientRepository.findByEnabledTrue()) {
                for (var link : linkRepository.findByClientIdOrderByIdAsc(client.getId())) {
                    if (link.isAllowCors() && link.getOrigin() != null) {
                        origins.add(link.getOrigin().toLowerCase(Locale.ROOT));
                    }
                }
            }
            return Set.copyOf(origins);
        }).contains(origin.toLowerCase(Locale.ROOT));
    }

    /** Drop cached links/origins after a link or client change. */
    public void invalidateLinks(Long clientId) {
        if (clientId != null) {
            links.invalidate(clientId);
        }
        corsOrigins.invalidateAll();
    }

    /**
     * Resolve a client by its key, using the cache. Returns
     * {@code Optional.empty()} for unknown keys (cached as misses for 30s
     * to prevent key-flooding amplifying into DB queries).
     */
    public Optional<OrganisationClient> findByClientKey(String clientKey) {
        return cache.get(clientKey.trim(),
                key -> clientRepository.findByClientKey(key));
    }

    /**
     * Invalidate a specific client entry (e.g. after token rotation or
     * enable/disable). Safe to call with unknown keys.
     */
    public void invalidate(String clientKey) {
        if (clientKey != null) {
            cache.invalidate(clientKey.trim());
        }
        corsOrigins.invalidateAll();
    }

    /** Invalidate the entire cache (e.g. after a bulk client operation). */
    public void invalidateAll() {
        cache.invalidateAll();
        links.invalidateAll();
        corsOrigins.invalidateAll();
    }
}
