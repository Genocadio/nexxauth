package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.service.audit.LogService;
import com.nexxserve.nexxauth.entity.LogEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repository for log entries. Uses {@link JpaSpecificationExecutor} so
 * {@link LogService} can compose filters
 * dynamically without needing a query method for every combination.
 */
public interface LogEntryRepository extends JpaRepository<LogEntry, Long>, JpaSpecificationExecutor<LogEntry> {

    /** Replace a deleted user's identifier wherever it was recorded as the
     * actor of an audit entry. The stable pseudonym keeps entries correlatable
     * without retaining personal data. */
    @Transactional
    @Modifying
    @Query("""
            update LogEntry l set l.actor = :redacted, l.detail = null
            where l.organisationId = :organisationId and l.actor = :identifier
            """)
    int redactActor(@Param("organisationId") Long organisationId,
                    @Param("identifier") String identifier,
                    @Param("redacted") String redacted);

    /** Addresses also appear in verification/reset audit details, sometimes
     * on entries whose actor is "system". Scrub those too. */
    @Transactional
    @Modifying
    @Query("""
            update LogEntry l set l.detail = :redacted
            where l.organisationId = :organisationId
              and l.detail is not null
              and l.detail like concat('%', :identifier, '%')
            """)
    int redactDetail(@Param("organisationId") Long organisationId,
                     @Param("identifier") String identifier,
                     @Param("redacted") String redacted);
}
