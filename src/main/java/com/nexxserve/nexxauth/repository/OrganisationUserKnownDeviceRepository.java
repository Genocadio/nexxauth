package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.OrganisationUserKnownDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrganisationUserKnownDeviceRepository extends JpaRepository<OrganisationUserKnownDevice, Long> {
    Optional<OrganisationUserKnownDevice> findByUserIdAndDeviceFingerprint(Long userId, String deviceFingerprint);
}
