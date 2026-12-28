package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PlatformUserCode;
import com.nexxserve.nexxauth.entity.PlatformUserCodePurpose;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformUserCodeRepository extends JpaRepository<PlatformUserCode, Long> {

    Optional<PlatformUserCode> findByPlatformUserIdAndPurpose(Long platformUserId, PlatformUserCodePurpose purpose);

    Optional<PlatformUserCode> findByTicketHashAndPurpose(String ticketHash, PlatformUserCodePurpose purpose);
}
