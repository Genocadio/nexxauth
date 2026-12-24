package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.OrganisationHealthHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;

public interface OrganisationHealthHistoryRepository extends JpaRepository<OrganisationHealthHistory, Long> {

    /** Snapshot closest to a target date for an organisation. */
    Optional<OrganisationHealthHistory> findTopByOrganisationIdAndSnapshotDateLessThanEqualOrderBySnapshotDateDesc(
            Long organisationId, LocalDate targetDate);

    /** Check if a snapshot already exists for this org on this date. */
    boolean existsByOrganisationIdAndSnapshotDate(Long organisationId, LocalDate snapshotDate);
}
