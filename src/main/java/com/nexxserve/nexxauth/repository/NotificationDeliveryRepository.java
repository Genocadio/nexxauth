package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long>,
        JpaSpecificationExecutor<NotificationDelivery> {

    Optional<NotificationDelivery> findByIdAndOrganisationId(Long id, Long organisationId);

    @EntityGraph(attributePaths = "organisation")
    Optional<NotificationDelivery> findFirstBySendId(String sendId);

    /** Notifications whose delivery report is due, oldest check first. */
    @EntityGraph(attributePaths = "organisation")
    List<NotificationDelivery> findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
            NotificationStatus status, Instant now, Pageable pageable);

    @Modifying
    @Transactional
    @Query("DELETE FROM NotificationDelivery d WHERE d.createdAt < :cutoff")
    int deleteCreatedBefore(Instant cutoff);
}
