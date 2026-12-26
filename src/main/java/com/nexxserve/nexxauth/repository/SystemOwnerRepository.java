package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.SystemOwner;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SystemOwnerRepository extends JpaRepository<SystemOwner, Long> {

    Optional<SystemOwner> findByEmail(String email);

    Optional<SystemOwner> findBySetupTokenHash(String setupTokenHash);
}
