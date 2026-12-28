package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, Long> {

    /** Oldest first, so the list keeps its order. */
    List<WebhookEndpoint> findByOrganisationIdOrderByCreatedAtAscIdAsc(Long organisationId);

    Optional<WebhookEndpoint> findByIdAndOrganisationId(Long id, Long organisationId);
}
