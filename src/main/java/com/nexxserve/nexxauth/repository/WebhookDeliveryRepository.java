package com.nexxserve.nexxauth.repository;

import org.springframework.data.repository.query.Param;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, Long> {

    /** Deliveries due an attempt, oldest first, with their organisation. */
    @EntityGraph(attributePaths = {"organisation", "endpoint"})
    List<WebhookDelivery> findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
            WebhookStatus status, Instant now, Pageable pageable);

    List<WebhookDelivery> findByOrganisationIdOrderByCreatedAtDesc(Long organisationId, Pageable pageable);

    Page<WebhookDelivery> findPageByOrganisationIdOrderByCreatedAtDesc(Long organisationId, Pageable pageable);

    Page<WebhookDelivery> findByOrganisationIdAndStatusOrderByCreatedAtDesc(Long organisationId, WebhookStatus status,
                                                                         Pageable pageable);

    Optional<WebhookDelivery> findByIdAndOrganisationId(Long id, Long organisationId);

    List<WebhookDelivery> findByEndpointIdAndStatus(Long endpointId, WebhookStatus status);

    /** Before an endpoint is removed: its deliveries keep their history, without it. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update WebhookDelivery d set d.endpoint = null where d.endpoint.id = :endpointId")
    int detachEndpoint(@Param("endpointId") Long endpointId);

    /** Newest first; {@code status} and {@code endpointId} narrow it when given. */
    @EntityGraph(attributePaths = "endpoint")
    @Query(value = """
            select d from WebhookDelivery d where d.organisation.id = :organisationId
              and (:status is null or d.status = :status)
              and (:endpointId is null or d.endpoint.id = :endpointId)
            order by d.createdAt desc, d.id desc""",
            countQuery = """
            select count(d) from WebhookDelivery d where d.organisation.id = :organisationId
              and (:status is null or d.status = :status)
              and (:endpointId is null or d.endpoint.id = :endpointId)""")
    Page<WebhookDelivery> search(@Param("organisationId") Long organisationId,
                                 @Param("status") WebhookStatus status,
                                 @Param("endpointId") Long endpointId, Pageable pageable);

    /** Removes finished deliveries created before {@code cutoff}. */
    @Modifying
    @Transactional
    @Query("DELETE FROM WebhookDelivery d WHERE d.status <> com.nexxserve.nexxauth.entity.WebhookStatus.PENDING "
            + "AND d.createdAt < :cutoff")
    int deleteFinishedBefore(Instant cutoff);

    long countByStatus(WebhookStatus status);

    /** When the oldest delivery in {@code status} was queued; null when there is none. */
    @Query("select min(d.createdAt) from WebhookDelivery d where d.status = :status")
    Instant oldestCreatedAt(@Param("status") WebhookStatus status);
}
