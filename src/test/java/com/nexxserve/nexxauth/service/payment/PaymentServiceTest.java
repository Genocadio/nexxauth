package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.request.CreatePaymentRequest;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.mapper.PaymentMapper;
import com.nexxserve.nexxauth.repository.PaymentEventRepository;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitProperties;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A provider that does not answer must leave the payment pending, never failed. */
class PaymentServiceTest {

    @Test
    void anUnansweredChargeStaysPendingForTheStatusCheck() {
        PaymentTracker tracker = mock(PaymentTracker.class);
        PaymentGateway gateway = mock(PaymentGateway.class);
        OrganisationPaymentMethodService methods = mock(OrganisationPaymentMethodService.class);
        RateLimitService rateLimits = mock(RateLimitService.class);
        when(rateLimits.tryConsume(anyString(), any())).thenReturn(Optional.empty());
        when(methods.requireReady(any(), eq(PaymentMethod.MOMO))).thenReturn(ProviderCredentials.managed());
        when(tracker.open(any(), any())).thenAnswer(call -> call.getArgument(0));
        when(gateway.charge(any(), any())).thenThrow(new IllegalStateException("read timed out"));
        when(gateway.newReference(any())).thenReturn("ref-chosen-first");
        when(tracker.apply(any(), any(), any(), any())).thenAnswer(call -> call.getArgument(0));

        Organisation organisation = new Organisation();
        organisation.setId(7L);
        PaymentService service = new PaymentService(mock(PaymentRepository.class),
                mock(PaymentEventRepository.class), tracker, methods, gateway,
                new NexxpayProperties(true, false, List.of("RWF"), Duration.ofMinutes(15)),
                rateLimits, new RateLimitProperties(), mock(PaymentMapper.class), mock(AuthAuditService.class),
                mock(PlatformServicePolicy.class), mock(PaymentRates.class));

        service.create(organisation, new CreatePaymentRequest(PaymentMethod.MOMO, 500L, "RWF",
                "+250788123456", null, null), null, "client:Backend");

        ArgumentCaptor<ProviderResult> result = ArgumentCaptor.forClass(ProviderResult.class);
        verify(tracker).apply(any(Payment.class), result.capture(), eq(PaymentEventSource.PROVIDER), any());
        assertThat(result.getValue().status()).isEqualTo(PaymentStatus.PENDING);
        // The reference was saved before the call, so the payment can still be looked up.
        ArgumentCaptor<Payment> opened = ArgumentCaptor.forClass(Payment.class);
        verify(tracker).open(opened.capture(), any());
        assertThat(opened.getValue().getProviderReference()).isEqualTo("ref-chosen-first");
    }
}
