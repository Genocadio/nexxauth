package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.OrganisationPaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrganisationPaymentMethodRepository extends JpaRepository<OrganisationPaymentMethod, Long> {

    List<OrganisationPaymentMethod> findByOrganisationId(Long organisationId);

    Optional<OrganisationPaymentMethod> findByOrganisationIdAndMethod(Long organisationId, PaymentMethod method);
}
