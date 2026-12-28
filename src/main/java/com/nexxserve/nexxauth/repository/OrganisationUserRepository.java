package com.nexxserve.nexxauth.repository;

import java.time.Instant;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrganisationUserRepository extends JpaRepository<OrganisationUser, Long>,
        JpaSpecificationExecutor<OrganisationUser> {

    /** A page's users with what the response shows, in one query. */
    @EntityGraph(attributePaths = {"roles", "emails", "phones"})
    List<OrganisationUser> findWithDetailsByIdIn(Collection<Long> ids);

    /** Accounts by state: [active, deactivated, deleted]. */
    @Query("""
            select coalesce(sum(case when u.deletedAt is null and u.enabled = true then 1 else 0 end), 0),
                   coalesce(sum(case when u.deletedAt is null and u.enabled = false then 1 else 0 end), 0),
                   coalesce(sum(case when u.deletedAt is not null then 1 else 0 end), 0)
            from OrganisationUser u where u.organisation.id = :organisationId""")
    List<Object[]> countByState(@Param("organisationId") Long organisationId);

    /** Live accounts with neither an email nor a phone. */
    @Query("""
            select count(u) from OrganisationUser u
            where u.organisation.id = :organisationId and u.deletedAt is null
              and not exists (select 1 from OrganisationUserEmail e where e.user = u)
              and not exists (select 1 from OrganisationUserPhone p where p.user = u)""")
    long countWithoutAddress(@Param("organisationId") Long organisationId);

    /** A live (not deleted) account of the organisation. */
    String LIVE = " u.organisation.id = :organisationId and u.deletedAt is null ";

    /**
     * The account has an email and it is unverified: the primary one, or, when
     * none is primary, all of them. Shared by the counts and the bulk updates
     * so "unverified" means one thing.
     */
    String EMAIL_UNVERIFIED = """
             exists (select 1 from OrganisationUserEmail e where e.user = u)
             and not exists (select 1 from OrganisationUserEmail e where e.user = u and e.verifiedAt is not null
                 and (e.isPrimary = true
                      or not exists (select 1 from OrganisationUserEmail p where p.user = u and p.isPrimary = true)))
            """;

    /** As {@link #EMAIL_UNVERIFIED}, for phones. */
    String PHONE_UNVERIFIED = """
             exists (select 1 from OrganisationUserPhone e where e.user = u)
             and not exists (select 1 from OrganisationUserPhone e where e.user = u and e.verifiedAt is not null
                 and (e.isPrimary = true
                      or not exists (select 1 from OrganisationUserPhone p where p.user = u and p.isPrimary = true)))
            """;

    /**
     * Live accounts with an unverified email; with {@code onlyNotRequired},
     * only those not yet asked to verify at next login.
     */
    @Query("select count(u) from OrganisationUser u where" + LIVE
            + "and (:onlyNotRequired = false or u.requireEmailVerificationAtNextLogin = false) and" + EMAIL_UNVERIFIED)
    long countEmailUnverified(@Param("organisationId") Long organisationId,
                              @Param("onlyNotRequired") boolean onlyNotRequired);

    /** As {@link #countEmailUnverified}, for phones. */
    @Query("select count(u) from OrganisationUser u where" + LIVE
            + "and (:onlyNotRequired = false or u.requirePhoneVerificationAtNextLogin = false) and" + PHONE_UNVERIFIED)
    long countPhoneUnverified(@Param("organisationId") Long organisationId,
                              @Param("onlyNotRequired") boolean onlyNotRequired);

    /** Live accounts with an unverified email that are not yet asked to verify it at next login. */
    @Query("select u.id from OrganisationUser u where" + LIVE
            + "and u.requireEmailVerificationAtNextLogin = false and" + EMAIL_UNVERIFIED)
    List<Long> findIdsToRequireEmailVerification(@Param("organisationId") Long organisationId);

    /** As {@link #findIdsToRequireEmailVerification}, for phones. */
    @Query("select u.id from OrganisationUser u where" + LIVE
            + "and u.requirePhoneVerificationAtNextLogin = false and" + PHONE_UNVERIFIED)
    List<Long> findIdsToRequirePhoneVerification(@Param("organisationId") Long organisationId);

    /** Asks these accounts to verify their email at next login; {@code dataHash} marks their tokens stale. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update OrganisationUser u set u.requireEmailVerificationAtNextLogin = true,
                   u.emailVerificationDueAt = :due, u.dataHash = :dataHash, u.updatedAt = :now
            where u.id in :ids""")
    int requireEmailVerification(@Param("ids") Collection<Long> ids, @Param("dataHash") String dataHash,
                                 @Param("now") Instant now, @Param("due") Instant due);

    /** As {@link #requireEmailVerification}, for phones. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update OrganisationUser u set u.requirePhoneVerificationAtNextLogin = true,
                   u.phoneVerificationDueAt = :due, u.dataHash = :dataHash, u.updatedAt = :now
            where u.id in :ids""")
    int requirePhoneVerification(@Param("ids") Collection<Long> ids, @Param("dataHash") String dataHash,
                                 @Param("now") Instant now, @Param("due") Instant due);

    /** Drops the "verify your email at next login" obligation from every live account of the organisation. */
    @Modifying(flushAutomatically = true)
    @Query("update OrganisationUser u set u.requireEmailVerificationAtNextLogin = false, u.dataHash = :dataHash,"
            + " u.updatedAt = :now where" + LIVE + "and u.requireEmailVerificationAtNextLogin = true")
    int clearEmailVerificationRequirement(@Param("organisationId") Long organisationId,
                                          @Param("dataHash") String dataHash, @Param("now") Instant now);

    /** As {@link #clearEmailVerificationRequirement}, for phones. */
    @Modifying(flushAutomatically = true)
    @Query("update OrganisationUser u set u.requirePhoneVerificationAtNextLogin = false, u.dataHash = :dataHash,"
            + " u.updatedAt = :now where" + LIVE + "and u.requirePhoneVerificationAtNextLogin = true")
    int clearPhoneVerificationRequirement(@Param("organisationId") Long organisationId,
                                          @Param("dataHash") String dataHash, @Param("now") Instant now);


    @EntityGraph(attributePaths = {"roles", "emails", "phones"})
    List<OrganisationUser> findByOrganisationIdOrderByCreatedAtAsc(Long organisationId);

    @EntityGraph(attributePaths = {"roles", "emails", "phones"})
    Optional<OrganisationUser> findByIdAndOrganisationId(Long id, Long organisationId);

    /** Auth lookup: roles + their permissions eagerly loaded so the org token
     * can carry fresh permissions computed outside a transaction. */
    @EntityGraph(attributePaths = {"roles.permissions", "organisation", "emails", "phones"})
    Optional<OrganisationUser> findWithRolesById(Long id);

    /** Auth lookup by the org's login identifier (username, or email when the
     * organisation uses email as username). */
    @EntityGraph(attributePaths = {"roles.permissions", "organisation", "emails", "phones"})
    Optional<OrganisationUser> findWithRolesByOrganisationIdAndUsername(Long organisationId, String username);

    @Query("SELECT u FROM OrganisationUser u JOIN u.emails e WHERE u.organisation.id = :organisationId AND LOWER(e.email) = LOWER(:email)")
    @EntityGraph(attributePaths = {"roles.permissions", "organisation", "emails", "phones"})
    Optional<OrganisationUser> findWithRolesByOrganisationIdAndEmail(@Param("organisationId") Long organisationId,
                                                                    @Param("email") String email);

    @Query("SELECT u FROM OrganisationUser u JOIN u.phones p WHERE u.organisation.id = :organisationId AND p.phone = :phone")
    @EntityGraph(attributePaths = {"roles.permissions", "organisation", "emails", "phones"})
    Optional<OrganisationUser> findWithRolesByOrganisationIdAndPhone(@Param("organisationId") Long organisationId,
                                                                    @Param("phone") String phone);

    @Query("SELECT u FROM OrganisationUser u JOIN u.emails e WHERE u.organisation.id = :organisationId AND LOWER(e.email) = LOWER(:email)")
    Optional<OrganisationUser> findByOrganisationIdAndEmail(@Param("organisationId") Long organisationId,
                                                            @Param("email") String email);

    @Query("SELECT u FROM OrganisationUser u JOIN u.phones p WHERE u.organisation.id = :organisationId AND p.phone = :phone")
    Optional<OrganisationUser> findByOrganisationIdAndPhone(@Param("organisationId") Long organisationId,
                                                            @Param("phone") String phone);

    Optional<OrganisationUser> findByOrganisationIdAndUsername(Long organisationId, String username);

    @Query("SELECT COUNT(p) > 0 FROM OrganisationUserPhone p WHERE p.organisation.id = :organisationId AND p.phone = :phone")
    boolean existsByOrganisationIdAndPhone(@Param("organisationId") Long organisationId,
                                           @Param("phone") String phone);

    long countByOrganisationId(Long organisationId);

    List<OrganisationUser> findAllByDeletedAtBefore(Instant cutoff);
}
