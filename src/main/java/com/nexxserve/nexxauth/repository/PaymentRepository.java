package com.nexxserve.nexxauth.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdAndOrganisationId(Long id, Long organisationId);

    Optional<Payment> findByOrganisationIdAndIdempotencyKey(Long organisationId, String idempotencyKey);

    Page<Payment> findByOrganisationIdOrderByCreatedAtDesc(Long organisationId, Pageable pageable);

    Page<Payment> findByOrganisationIdAndStatusOrderByCreatedAtDesc(Long organisationId, PaymentStatus status,
                                                                     Pageable pageable);

    Page<Payment> findByOrganisationIdAndNeedsReviewTrueOrderByCreatedAtDesc(Long organisationId, Pageable pageable);

    /** Pending payments due a status check, oldest first, with their organisation. */
    @EntityGraph(attributePaths = "organisation")
    List<Payment> findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(PaymentStatus status, Instant now,
                                                                                Pageable pageable);

    long countByStatus(PaymentStatus status);

    long countByNeedsReviewTrue();

    /** When the oldest payment in {@code status} was opened; null when there is none. */
    @Query("select min(p.createdAt) from Payment p where p.status = :status")
    Instant oldestCreatedAt(@Param("status") PaymentStatus status);
}
