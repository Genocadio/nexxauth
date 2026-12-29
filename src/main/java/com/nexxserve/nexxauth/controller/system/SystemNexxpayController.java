package com.nexxserve.nexxauth.controller.system;

import com.nexxserve.nexxauth.dto.request.PaymentRatesRequest;
import com.nexxserve.nexxauth.dto.request.PlatformPaymentRateRequest;
import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.dto.response.PaymentEventResponse;
import com.nexxserve.nexxauth.dto.response.PaymentSink;
import com.nexxserve.nexxauth.dto.response.PlatformPaymentRateResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentSummaryResponse;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.service.payment.PaymentRates;
import com.nexxserve.nexxauth.service.payment.SystemPayments;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import com.nexxserve.nexxauth.dto.request.EnabledRequest;
import com.nexxserve.nexxauth.dto.request.PaymentCredentialsRequest;
import com.nexxserve.nexxauth.dto.response.PaymentKeysTestResponse;
import com.nexxserve.nexxauth.dto.response.SystemNexxpayResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.payment.NexxpayProviderAccounts;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * NexxPay's own setup, for the system owner only: which payment methods are
 * offered to platforms, and NexxPay's provider keys for each (the fields the
 * method's provider asks for). Secret keys are write-only.
 */
@RestController
@RequestMapping("/system/services/nexxpay")
public class SystemNexxpayController {

    private final NexxpayProviderAccounts accounts;
    private final PaymentRates rates;
    private final SystemPayments payments;
    private final PlatformRepository platforms;

    public SystemNexxpayController(NexxpayProviderAccounts accounts, PaymentRates rates, SystemPayments payments,
                                   PlatformRepository platforms) {
        this.accounts = accounts;
        this.rates = rates;
        this.payments = payments;
        this.platforms = platforms;
    }

    @GetMapping("/config")
    public SystemNexxpayResponse config() {
        return accounts.config();
    }

    /** Offers the method to platforms, or stops offering it. */
    @PutMapping("/methods/{method}")
    public SystemPaymentMethodResponse setOffered(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                  @PathVariable PaymentMethod method,
                                                  @Valid @RequestBody EnabledRequest request) {
        return accounts.setOffered(method, request.enabled(), owner.auditName());
    }

    /** Saves NexxPay's keys for the method; a field sent blank keeps its saved value. */
    @PutMapping("/methods/{method}/keys")
    public SystemPaymentMethodResponse setKeys(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                               @PathVariable PaymentMethod method,
                                               @Valid @RequestBody PaymentCredentialsRequest request) {
        return accounts.setKeys(method, request.credentials(), owner.auditName());
    }

    @DeleteMapping("/methods/{method}/keys")
    public SystemPaymentMethodResponse removeKeys(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                  @PathVariable PaymentMethod method) {
        return accounts.removeKeys(method, owner.auditName());
    }

    /** Asks the provider whether the saved keys work, without moving money. */
    @PostMapping("/methods/{method}/keys/test")
    public PaymentKeysTestResponse testKeys(@PathVariable PaymentMethod method) {
        return accounts.testKeys(method);
    }

    /** The provider's rate and the platforms' default rate for a method, in basis points (250 = 2.5 %). */
    @PutMapping("/methods/{method}/rates")
    public SystemPaymentMethodResponse setRates(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                @PathVariable PaymentMethod method,
                                                @Valid @RequestBody PaymentRatesRequest request) {
        return accounts.setRates(method, request.providerRateBps(), request.defaultRateBps(), owner.auditName());
    }

    /** What one platform pays for each method. */
    @GetMapping("/platforms/{platformSlug}/rates")
    public List<PlatformPaymentRateResponse> platformRates(@PathVariable String platformSlug) {
        return rates.forPlatform(platform(platformSlug));
    }

    /** Gives a platform its own rate for a method, or (with null) puts it back on the default. */
    @PutMapping("/platforms/{platformSlug}/methods/{method}/rate")
    public PlatformPaymentRateResponse setPlatformRate(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                       @PathVariable String platformSlug,
                                                       @PathVariable PaymentMethod method,
                                                       @Valid @RequestBody PlatformPaymentRateRequest request) {
        return rates.setPlatformRate(platform(platformSlug), method, request.rateBps(), owner.auditName());
    }

    /**
     * Every payment on every platform, newest first. Days are counted in
     * {@code zone} (default UTC); without dates, the last 30 days.
     */
    @GetMapping("/payments")
    public PageResponse<SystemPaymentResponse> payments(@ModelAttribute PaymentQuery query,
                                                        @RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "50") int size) {
        return payments.list(query.filter(), page, size);
    }

    /** Totals by DAY, MONTH, PLATFORM, ORGANISATION, METHOD, PROVIDER or SINK, per currency. */
    @GetMapping("/payments/summary")
    public SystemPaymentSummaryResponse summary(@ModelAttribute PaymentQuery query,
                                                @RequestParam(defaultValue = "DAY") SystemPayments.GroupBy groupBy) {
        return payments.summary(query.filter(), groupBy);
    }

    @GetMapping("/payments/{paymentId}/events")
    public List<PaymentEventResponse> events(@PathVariable Long paymentId) {
        return payments.events(paymentId);
    }

    /** The filters of the payment list and summary; each is optional. */
    public record PaymentQuery(@Nullable String platform, @Nullable Long organisationId,
                               @Nullable PaymentMethod method, @Nullable String provider,
                               @Nullable PaymentStatus status, @Nullable PaymentSink sink,
                               @Nullable Boolean sandbox, @Nullable Boolean needsReview,
                               @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @Nullable String zone) {

        SystemPayments.Filter filter() {
            return new SystemPayments.Filter(platform, organisationId, method, provider, status, sink, sandbox,
                    needsReview, from, to, zone);
        }
    }

    private Platform platform(String slug) {
        return platforms.findBySlug(slug).orElseThrow(() -> ResourceNotFoundException.of("Platform", slug));
    }
}
