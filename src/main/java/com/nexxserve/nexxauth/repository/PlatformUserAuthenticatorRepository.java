package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PlatformUserAuthenticator;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformUserAuthenticatorRepository extends JpaRepository<PlatformUserAuthenticator, Long> {

    Optional<PlatformUserAuthenticator> findByPlatformUserId(Long platformUserId);

    Optional<PlatformUserAuthenticator> findByTicketHash(String ticketHash);

    boolean existsByPlatformUserIdAndEnabledAtIsNotNull(Long platformUserId);
}
