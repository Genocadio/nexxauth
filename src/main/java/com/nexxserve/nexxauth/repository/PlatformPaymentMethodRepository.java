package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PlatformPaymentMethod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlatformPaymentMethodRepository extends JpaRepository<PlatformPaymentMethod, Long> {

    List<PlatformPaymentMethod> findByPlatformId(Long platformId);

    Optional<PlatformPaymentMethod> findByPlatformIdAndMethod(Long platformId, PaymentMethod method);
}
