package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.response.PlatformPaymentRateResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.NexxpayProviderAccount;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformPaymentMethod;
import com.nexxserve.nexxauth.repository.NexxpayProviderAccountRepository;
import com.nexxserve.nexxauth.repository.PlatformPaymentMethodRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What NexxPay charges, in basis points (1 bp = 0.01 %, 250 = 2.5 %).
 *
 * <ul>
 *   <li>Per method, the provider's rate (what it charges NexxPay) and a default
 *       rate for platforms.</li>
 *   <li>Per platform and method, an optional rate of its own.</li>
 * </ul>
 * Only the system owner sets them (through {@code /system/**}); platforms see
 * their rate and nothing else. Each payment keeps the rates and amounts of the
 * moment it was created, so a later change never rewrites the past.
 */
@Service
public class PaymentRates {

    /** 100 %. */
    public static final int MAX_BPS = 10_000;

    private final NexxpayProviderAccountRepository accounts;
    private final PlatformPaymentMethodRepository platformMethods;
    private final AuthAuditService audit;

    public PaymentRates(NexxpayProviderAccountRepository accounts, PlatformPaymentMethodRepository platformMethods,
                        AuthAuditService audit) {
        this.accounts = accounts;
        this.platformMethods = platformMethods;
        this.audit = audit;
    }

    /** The rates in force for a platform's method. */
    public record Rate(int rateBps, @Nullable Integer customRateBps, int defaultRateBps, int providerRateBps) {

        public int marginBps() {
            return rateBps - providerRateBps;
        }
    }

    @Transactional(readOnly = true)
    public Rate rateFor(@Nullable Long platformId, PaymentMethod method) {
        NexxpayProviderAccount account = accounts.findByMethod(method).orElse(null);
        int providerRate = account == null ? 0 : account.getProviderRateBps();
        int defaultRate = account == null ? 0 : account.getDefaultRateBps();
        Integer custom = platformId == null ? null : platformMethods.findByPlatformIdAndMethod(platformId, method)
                .map(PlatformPaymentMethod::getRateBps).orElse(null);
        return new Rate(custom != null ? custom : defaultRate, custom, defaultRate, providerRate);
    }

    /**
     * Fixes a new payment's charges: for a payment into NexxPay's account
     * (MANAGED), the platform's rate, the fee, the provider's cost and what
     * NexxPay will owe the organisation. A BYOK payment lands in the tenant's
     * own account: nothing is charged or owed.
     */
    public void price(Payment payment) {
        if (payment.getMode() != PaymentMode.MANAGED) {
            return;
        }
        Long platformId = payment.getOrganisation().getPlatform() == null ? null
                : payment.getOrganisation().getPlatform().getId();
        Rate rate = rateFor(platformId, payment.getMethod());
        long fee = share(payment.getAmountMinor(), rate.rateBps());
        payment.setFeeRateBps(rate.rateBps());
        payment.setProviderRateBps(rate.providerRateBps());
        payment.setFeeMinor(fee);
        payment.setProviderFeeMinor(share(payment.getAmountMinor(), rate.providerRateBps()));
        payment.setNetMinor(payment.getAmountMinor() - fee);
    }

    /** {@code bps} of {@code amountMinor}, rounded half up to the smallest unit. */
    public static long share(long amountMinor, int bps) {
        return BigDecimal.valueOf(amountMinor).multiply(BigDecimal.valueOf(bps))
                .divide(BigDecimal.valueOf(MAX_BPS), 0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Every method's rates for one platform. */
    @Transactional(readOnly = true)
    public List<PlatformPaymentRateResponse> forPlatform(Platform platform) {
        return Arrays.stream(PaymentMethod.values()).map(method -> view(method, rateFor(platform.getId(), method)))
                .toList();
    }

    /** The owner sets (or, with null, clears) a platform's own rate for a method. */
    @Transactional
    public PlatformPaymentRateResponse setPlatformRate(Platform platform, PaymentMethod method,
                                                       @Nullable Integer rateBps, String actor) {
        PlatformPaymentMethod row = platformMethods.findByPlatformIdAndMethod(platform.getId(), method)
                .orElseGet(() -> new PlatformPaymentMethod(platform, method));
        row.setRateBps(rateBps);
        platformMethods.save(row);
        audit.logPlatform(LogLevel.WARN, LogCategory.PAYMENTS, AuthAuditService.PAYMENT_RATE_CHANGED, actor,
                platform, "method=" + method + " rateBps=" + (rateBps == null ? "default" : rateBps));
        return view(method, rateFor(platform.getId(), method));
    }

    private static PlatformPaymentRateResponse view(PaymentMethod method, Rate rate) {
        return new PlatformPaymentRateResponse(method, rate.rateBps(), rate.customRateBps(), rate.defaultRateBps(),
                rate.providerRateBps(), rate.marginBps());
    }
}
