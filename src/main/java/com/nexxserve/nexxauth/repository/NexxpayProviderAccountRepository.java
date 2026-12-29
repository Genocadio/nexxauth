package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.NexxpayProviderAccount;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NexxpayProviderAccountRepository extends JpaRepository<NexxpayProviderAccount, Long> {

    Optional<NexxpayProviderAccount> findByMethod(PaymentMethod method);
}
