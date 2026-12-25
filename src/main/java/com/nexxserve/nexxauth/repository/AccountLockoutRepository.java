package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.AccountLockout;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

public interface AccountLockoutRepository extends JpaRepository<AccountLockout, String> {

    /** Row lock so concurrent failures for the same key count one by one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from AccountLockout l where l.lockKey = :key")
    Optional<AccountLockout> findForUpdate(@Param("key") String key);

    @Modifying
    @Query("delete from AccountLockout l where l.lockKey = :key")
    void deleteByKey(@Param("key") String key);

    /** Rows idle since before {@code before} hold neither a count nor a lock. */
    @Transactional
    @Modifying
    @Query("delete from AccountLockout l where l.updatedAt < :before and (l.lockedUntil is null or l.lockedUntil < :before)")
    int deleteIdleBefore(@Param("before") Instant before);
}
