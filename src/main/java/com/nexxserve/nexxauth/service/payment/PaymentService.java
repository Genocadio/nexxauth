package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.dto.request.CreatePaymentRequest;
import com.nexxserve.nexxauth.dto.response.PaymentEventResponse;
import com.nexxserve.nexxauth.dto.response.PaymentResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEvent;
import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import com.nexxserve.nexxauth.exception.TooManyRequestsException;
import com.nexxserve.nexxauth.mapper.PaymentMapper;
import com.nexxserve.nexxauth.repository.PaymentEventRepository;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitProperties;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.Phones;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates and reads a tenant's payments. A payment is stored as pending
 * before the provider is asked, so a provider failure never loses it; the
 * provider call runs outside any database transaction. When the provider's
 * answer is unknown (a timeout, an outage) the payment stays pending and
 * {@link PaymentStatusChecker} finds out what happened: failing it would risk
 * telling the tenant "failed" for money that was in fact collected.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    /** Something shaped like a card number: card details never pass through NexxPay. */
    private static final Pattern CARD_NUMBER = Pattern.compile("[0-9 -]{12,23}");

    private final PaymentRepository repository;
    private final PaymentEventRepository events;
    private final PaymentTracker tracker;
    private final OrganisationPaymentMethodService methods;
    private final PaymentGateway gateway;
    private final PaymentRates rates;
    private final NexxpayProperties properties;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final PaymentMapper mapper;
    private final AuthAuditService audit;
    private final PlatformServicePolicy servicePolicy;

    public PaymentService(PaymentRepository repository, PaymentEventRepository events, PaymentTracker tracker,
                          OrganisationPaymentMethodService methods, PaymentGateway gateway,
                          NexxpayProperties properties, RateLimitService rateLimits,
                          RateLimitProperties rateLimitProperties, PaymentMapper mapper, AuthAuditService audit,
                          PlatformServicePolicy servicePolicy, PaymentRates rates) {
        this.rates = rates;
        this.repository = repository;
        this.events = events;
        this.tracker = tracker;
        this.methods = methods;
        this.gateway = gateway;
        this.properties = properties;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.mapper = mapper;
        this.audit = audit;
        this.servicePolicy = servicePolicy;
    }

    /** The payment, and whether this call created it (false: an idempotent repeat). */
    public record Created(PaymentResponse payment, boolean created) {
    }

    public Created create(Organisation organisation, CreatePaymentRequest request, String idempotencyKey,
                          String requestedBy) {
        if (!properties.enabled()) {
            throw new ServiceUnavailableException("NexxPay is coming soon");
        }
        if (organisation.getPlatform() != null
                && !servicePolicy.serviceEnabled(organisation.getPlatform().getId(), PlatformService.NEXXPAY)) {
            throw new ServiceUnavailableException("NexxPay is turned off for this platform");
        }
        String key = validKey(idempotencyKey);
        if (key != null) {
            Payment existing = repository.findByOrganisationIdAndIdempotencyKey(organisation.getId(), key)
                    .orElse(null);
            if (existing != null) {
                return repeat(existing, request);
            }
        }
        rateLimits.tryConsume("payments:" + organisation.getId(), rateLimitProperties.getPayments())
                .ifPresent(retryAfter -> {
                    throw new TooManyRequestsException("Too many payments, retry in " + retryAfter + "s",
                            retryAfter);
                });
        ProviderCredentials credentials = methods.requireReady(organisation, request.method());
        Payment payment = newPayment(organisation, request, key, requestedBy);
        payment.setMode(credentials.mode());
        payment.setProvider(payment.isSandbox() ? "sandbox"
                : gateway.provider(payment.getMethod()).map(PaymentProvider::id).orElse(null));
        rates.price(payment);
        // Saved before the call: a call that times out can still be looked up.
        payment.setProviderReference(gateway.newReference(payment));
        try {
            payment = tracker.open(payment, Instant.now());
        } catch (DataIntegrityViolationException raced) {
            return repeat(repository.findByOrganisationIdAndIdempotencyKey(organisation.getId(), key)
                    .orElseThrow(() -> raced), request);
        }
        payment = tracker.apply(payment, charge(payment, credentials), PaymentEventSource.PROVIDER, Instant.now());
        audit.logPersisted(LogLevel.INFO, LogCategory.PAYMENTS, AuthAuditService.PAYMENT_CREATED, requestedBy,
                organisation.getSlug(), organisation.getId(), "id=" + payment.getId() + " method="
                        + payment.getMethod() + " amount=" + payment.getAmountMinor() + " " + payment.getCurrency()
                        + " status=" + payment.getStatus() + (payment.isSandbox() ? " sandbox" : ""));
        return new Created(mapper.toResponse(payment), true);
    }

    /** Clears a payment's review flag; 409 when it is not flagged. */
    public PaymentResponse resolveReview(Organisation organisation, Long paymentId, String note, String reviewedBy) {
        Payment payment = repository.findByIdAndOrganisationId(paymentId, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
        if (!payment.isNeedsReview()) {
            throw new ConflictException("This payment is not flagged for review");
        }
        payment = tracker.resolveReview(payment, note.strip(), reviewedBy);
        audit.logPersisted(LogLevel.INFO, LogCategory.PAYMENTS, AuthAuditService.PAYMENT_REVIEWED, reviewedBy,
                organisation.getSlug(), organisation.getId(), "id=" + payment.getId());
        return mapper.toResponse(payment);
    }

    public PaymentResponse get(Organisation organisation, Long paymentId) {
        return repository.findByIdAndOrganisationId(paymentId, organisation.getId())
                .map(mapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
    }

    /**
     * Newest first; only payments in {@code status} when it is given, and only
     * those flagged for review when {@code needsReview} is true.
     */
    public Page<PaymentResponse> list(Organisation organisation, PaymentStatus status, boolean needsReview,
                                      int page, int size) {
        PageRequest pageable = PageResponse.request(page, size, Sort.unsorted());
        Long orgId = organisation.getId();
        Page<Payment> found;
        if (needsReview) {
            found = repository.findByOrganisationIdAndNeedsReviewTrueOrderByCreatedAtDesc(orgId, pageable);
        } else if (status != null) {
            found = repository.findByOrganisationIdAndStatusOrderByCreatedAtDesc(orgId, status, pageable);
        } else {
            found = repository.findByOrganisationIdOrderByCreatedAtDesc(orgId, pageable);
        }
        return found.map(mapper::toResponse);
    }

    /** The payment's history, oldest first. */
    public List<PaymentEventResponse> events(Organisation organisation, Long paymentId) {
        Payment payment = repository.findByIdAndOrganisationId(paymentId, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
        return events.findByPaymentIdOrderByCreatedAtAsc(payment.getId()).stream()
                // Written in the same instant, "requested" still comes before the outcome.
                .sorted(Comparator.comparing(PaymentEvent::getCreatedAt)
                        .thenComparing(event -> event.getStatus().isFinal()))
                .map(mapper::toResponse)
                .toList();
    }

    private Payment newPayment(Organisation organisation, CreatePaymentRequest request, String key,
                               String requestedBy) {
        String currency = request.currency();
        if (!properties.currencies().contains(currency)) {
            throw new BadRequestException("Currency must be one of " + properties.currencies());
        }
        Payment payment = new Payment();
        payment.setOrganisation(organisation);
        payment.setMethod(request.method());
        payment.setAmountMinor(request.amount());
        payment.setCurrency(currency);
        payment.setPayer(payer(request.method(), request.payer()));
        payment.setReference(request.reference());
        payment.setDescription(request.description());
        payment.setIdempotencyKey(key);
        payment.setSandbox(properties.sandbox());
        payment.setRequestedBy(requestedBy);
        return payment;
    }

    /** The provider's answer; when it is unknown, the payment stays pending to be checked. */
    private ProviderResult charge(Payment payment, ProviderCredentials credentials) {
        try {
            return gateway.charge(payment, credentials);
        } catch (RuntimeException e) {
            log.error("Payment {} has no answer from the provider yet; checking it later", payment.getId(), e);
            return ProviderResult.pending(null);
        }
    }

    private static String payer(PaymentMethod method, String payer) {
        String trimmed = payer == null || payer.isBlank() ? null : payer.trim();
        if (method == PaymentMethod.CARD) {
            if (trimmed != null && CARD_NUMBER.matcher(trimmed).matches()) {
                throw new BadRequestException("Never send card details: the card provider collects them");
            }
            return trimmed;
        }
        if (trimmed == null) {
            throw new BadRequestException("payer (the payer's phone number) is required for " + method);
        }
        return Phones.requireInternational(trimmed);
    }

    private static String validKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new BadRequestException("Idempotency-Key must be 1-100 letters, digits or . _ : -");
        }
        return key;
    }

    /**
     * A repeated idempotency key returns the first payment, if the request is
     * the same one: same method, amount, currency, payer and reference.
     */
    private Created repeat(Payment existing, CreatePaymentRequest request) {
        boolean same = existing.getMethod() == request.method()
                && existing.getAmountMinor() == request.amount()
                && existing.getCurrency().equals(request.currency())
                && Objects.equals(existing.getPayer(), payer(request.method(), request.payer()))
                && Objects.equals(existing.getReference(), request.reference());
        if (!same) {
            throw new ConflictException("Idempotency-Key was already used for a different payment");
        }
        return new Created(mapper.toResponse(existing), false);
    }
}
