package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.request.UpdateOrganisationPaymentMethodRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationPaymentMethodResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationPaymentsConfigResponse;
import com.nexxserve.nexxauth.dto.response.PlatformPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationPaymentMethod;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.repository.OrganisationPaymentMethodRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nexxserve.nexxauth.security.jwt.ResealBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A tenant's payment methods: on or off, run through NexxPay's provider
 * account ({@code MANAGED}) or its own ({@code BYOK}), always within what its
 * platform allows. A method is ready when payments with it can be created.
 */
@Service
public class OrganisationPaymentMethodService {

    private static final Logger log = LoggerFactory.getLogger(OrganisationPaymentMethodService.class);

    private final OrganisationPaymentMethodRepository repository;
    private final PlatformPaymentMethodService platformMethods;
    private final PaymentCredentialSealer sealer;
    private final NexxpayProperties properties;
    private final AuthAuditService audit;

    public OrganisationPaymentMethodService(OrganisationPaymentMethodRepository repository,
                                            PlatformPaymentMethodService platformMethods,
                                            PaymentCredentialSealer sealer, NexxpayProperties properties,
                                            AuthAuditService audit) {
        this.repository = repository;
        this.platformMethods = platformMethods;
        this.sealer = sealer;
        this.properties = properties;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public OrganisationPaymentsConfigResponse config(Organisation organisation) {
        Map<PaymentMethod, PlatformPaymentMethodResponse> allowed =
                platformMethods.methodsOf(organisation.getPlatform().getId());
        Map<PaymentMethod, OrganisationPaymentMethod> rows = repository.findByOrganisationId(organisation.getId())
                .stream().collect(Collectors.toMap(OrganisationPaymentMethod::getMethod, Function.identity()));
        return new OrganisationPaymentsConfigResponse(properties.enabled(), properties.sandbox(),
                properties.currencies(), Arrays.stream(PaymentMethod.values())
                .map(method -> view(allowed.get(method), rows.get(method))).toList());
    }

    @Transactional
    public OrganisationPaymentMethodResponse update(Organisation organisation, PaymentMethod method,
                                                    UpdateOrganisationPaymentMethodRequest request, String actor) {
        PlatformPaymentMethodResponse allowed = allowedFor(organisation, method);
        if (request.enabled() && !allowed.enabled()) {
            throw new ConflictException(method + " is not available for this organisation");
        }
        if (request.mode() == PaymentMode.BYOK && !allowed.allowByok()) {
            throw new ConflictException("This platform does not allow own provider keys for " + method);
        }
        OrganisationPaymentMethod row = rowFor(organisation, method);
        row.setEnabled(request.enabled());
        row.setMode(request.mode());
        repository.save(row);
        log(organisation, actor, AuthAuditService.PAYMENT_METHOD_CHANGED,
                "method=" + method + " enabled=" + row.isEnabled() + " mode=" + row.getMode());
        return view(allowed, row);
    }

    /** Replaces the tenant's own credentials for the method; they are never returned. */
    @Transactional
    public OrganisationPaymentMethodResponse setCredentials(Organisation organisation, PaymentMethod method,
                                                            Map<String, String> credentials, String actor) {
        PlatformPaymentMethodResponse allowed = allowedFor(organisation, method);
        if (!allowed.allowByok()) {
            throw new ConflictException("This platform does not allow own provider keys for " + method);
        }
        OrganisationPaymentMethod row = rowFor(organisation, method);
        sealer.seal(row, credentials);
        row.setCredentialsUpdatedAt(Instant.now());
        repository.save(row);
        log(organisation, actor, AuthAuditService.PAYMENT_CREDENTIALS_SET,
                "method=" + method + " fields=" + credentials.keySet().stream().sorted().toList());
        return view(allowed, row);
    }

    @Transactional
    public OrganisationPaymentMethodResponse removeCredentials(Organisation organisation, PaymentMethod method,
                                                               String actor) {
        OrganisationPaymentMethod row = rowFor(organisation, method);
        if (row.hasCredentials()) {
            row.setCredentialsCiphertext(null);
            row.setCredentialsUpdatedAt(null);
            repository.save(row);
            log(organisation, actor, AuthAuditService.PAYMENT_CREDENTIALS_REMOVED, "method=" + method);
        }
        return view(allowedFor(organisation, method), row);
    }

    /**
     * The provider account a new payment with {@code method} runs through.
     *
     * @throws ConflictException when the method is not ready, with the reason
     */
    @Transactional(readOnly = true)
    public ProviderCredentials requireReady(Organisation organisation, PaymentMethod method) {
        PlatformPaymentMethodResponse allowed = allowedFor(organisation, method);
        OrganisationPaymentMethod row = repository.findByOrganisationIdAndMethod(organisation.getId(), method)
                .orElse(null);
        if (!allowed.enabled() || row == null || !row.isEnabled()) {
            throw new ConflictException(method + " payments are not enabled for this organisation");
        }
        if (row.getMode() == PaymentMode.MANAGED) {
            return ProviderCredentials.managed();
        }
        if (!allowed.allowByok()) {
            throw new ConflictException("This platform no longer allows own provider keys for " + method);
        }
        if (!row.hasCredentials()) {
            throw new ConflictException("Set your " + method + " provider credentials first");
        }
        return sealer.open(row);
    }

    /**
     * The provider account an existing payment ran through, to ask about its
     * status: the mode it was created with, even if the tenant has since
     * switched or turned the method off.
     *
     * @throws IllegalStateException when the tenant removed the credentials it used
     */
    @Transactional(readOnly = true)
    public ProviderCredentials credentialsFor(Payment payment) {
        if (payment.getMode() == PaymentMode.MANAGED || payment.isSandbox()) {
            return ProviderCredentials.managed();
        }
        return repository.findByOrganisationIdAndMethod(payment.getOrganisation().getId(), payment.getMethod())
                .filter(OrganisationPaymentMethod::hasCredentials)
                .map(sealer::open)
                .orElseThrow(() -> new IllegalStateException(
                        "The tenant's own " + payment.getMethod() + " credentials were removed"));
    }

    /** Seals one page of stored BYOK credentials with the current encryption key. */
    @Transactional
    public ResealBatch resealCredentials(int page, int size) {
        Page<OrganisationPaymentMethod> rows = repository.findAll(PageRequest.of(page, size, Sort.by("id")));
        int n = 0;
        for (OrganisationPaymentMethod row : rows) {
            if (!row.hasCredentials() || sealer.isCurrent(row)) {
                continue;
            }
            try {
                sealer.reseal(row);
                n++;
            } catch (GeneralSecurityException e) {
                log.warn("Payment credentials of organisation {} ({}) do not open with any configured "
                        + "encryption key; the tenant must set them again", row.getOrganisation().getId(), row.getMethod());
            }
        }
        return new ResealBatch(n, rows.hasNext());
    }

    private PlatformPaymentMethodResponse allowedFor(Organisation organisation, PaymentMethod method) {
        return platformMethods.methodsOf(organisation.getPlatform().getId()).get(method);
    }

    private OrganisationPaymentMethod rowFor(Organisation organisation, PaymentMethod method) {
        return repository.findByOrganisationIdAndMethod(organisation.getId(), method)
                .orElseGet(() -> new OrganisationPaymentMethod(organisation, method));
    }

    private static OrganisationPaymentMethodResponse view(PlatformPaymentMethodResponse allowed,
                                                          OrganisationPaymentMethod row) {
        boolean enabled = row != null && row.isEnabled();
        PaymentMode mode = row != null ? row.getMode() : PaymentMode.MANAGED;
        boolean credentialsSet = row != null && row.hasCredentials();
        boolean ready = allowed.enabled() && enabled
                && (mode == PaymentMode.MANAGED || (allowed.allowByok() && credentialsSet));
        return new OrganisationPaymentMethodResponse(allowed.method(), allowed.enabled(), allowed.allowByok(),
                enabled, mode, credentialsSet, row != null ? row.getCredentialsUpdatedAt() : null, ready);
    }

    private void log(Organisation organisation, String actor, String event, String detail) {
        audit.logPersisted(LogLevel.INFO, LogCategory.PAYMENTS, event, actor,
                organisation.getSlug(), organisation.getId(), detail);
    }
}
