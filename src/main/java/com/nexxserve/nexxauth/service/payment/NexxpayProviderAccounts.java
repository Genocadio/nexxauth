package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.response.PaymentKeyState;
import com.nexxserve.nexxauth.dto.response.PaymentKeysTestResponse;
import com.nexxserve.nexxauth.dto.response.PaymentProviderField;
import com.nexxserve.nexxauth.dto.response.PaymentProviderResponse;
import com.nexxserve.nexxauth.dto.response.SystemNexxpayResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.NexxpayProviderAccount;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.repository.NexxpayProviderAccountRepository;
import com.nexxserve.nexxauth.security.jwt.ResealBatch;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * NexxPay's own provider accounts, set by the system owner: which methods are
 * offered to platforms, and the operator's keys {@code MANAGED} payments run
 * through. The fields asked for are the provider's ({@link PaymentProvider#fields()}),
 * so adding a provider needs no change here.
 */
@Service
public class NexxpayProviderAccounts {

    private static final Logger log = LoggerFactory.getLogger(NexxpayProviderAccounts.class);

    private final NexxpayProviderAccountRepository repository;
    private final PaymentGateway gateway;
    private final PaymentCredentialSealer sealer;
    private final NexxpayProperties properties;
    private final AuthAuditService audit;

    public NexxpayProviderAccounts(NexxpayProviderAccountRepository repository, PaymentGateway gateway,
                                   PaymentCredentialSealer sealer, NexxpayProperties properties,
                                   AuthAuditService audit) {
        this.repository = repository;
        this.gateway = gateway;
        this.sealer = sealer;
        this.properties = properties;
        this.audit = audit;
    }

    /**
     * Platforms may use {@code method}: NexxPay is on, the owner offers it,
     * and it can run (a provider exists, or every payment is simulated).
     */
    @Transactional(readOnly = true)
    public boolean offers(PaymentMethod method) {
        return properties.enabled() && runnable(method)
                && repository.findByMethod(method).map(NexxpayProviderAccount::isOffered).orElse(false);
    }

    /**
     * The keys {@code MANAGED} payments with {@code method} run through: empty
     * in sandbox (nothing is called), the operator's otherwise.
     *
     * @throws ConflictException when they are not set
     */
    @Transactional(readOnly = true)
    public ProviderCredentials managedCredentials(PaymentMethod method) {
        if (properties.sandbox()) {
            return ProviderCredentials.managed();
        }
        return savedKeys(method)
                .map(values -> new ProviderCredentials(PaymentMode.MANAGED, values))
                .orElseThrow(() -> new ConflictException("NexxPay's " + method
                        + " account is not set up yet; use your own keys or try later"));
    }

    /** {@code MANAGED} payments with {@code method} can run now. */
    @Transactional(readOnly = true)
    public boolean managedReady(PaymentMethod method) {
        if (properties.sandbox()) {
            return true;
        }
        Optional<PaymentProvider> provider = gateway.provider(method);
        return provider.isPresent() && savedKeys(method)
                .map(values -> ProviderCredentialRules.complete(provider.get().fields(), values)).orElse(false);
    }

    @Transactional(readOnly = true)
    public SystemNexxpayResponse config() {
        return new SystemNexxpayResponse(properties.enabled(), properties.sandbox(), properties.currencies(),
                Arrays.stream(PaymentMethod.values()).map(this::view).toList());
    }

    @Transactional
    public SystemPaymentMethodResponse setOffered(PaymentMethod method, boolean offered, String actor) {
        if (offered && !runnable(method)) {
            throw new ConflictException("No " + method + " provider is integrated yet: it can only be offered "
                    + "while NexxPay runs in sandbox");
        }
        NexxpayProviderAccount row = rowFor(method);
        row.setOffered(offered);
        row.setUpdatedBy(actor);
        repository.save(row);
        log(actor, AuthAuditService.PAYMENT_METHOD_CHANGED, "operator method=" + method + " offered=" + offered);
        return view(method);
    }

    /** Sets the provider's rate and the platforms' default rate for a method, in basis points. */
    @Transactional
    public SystemPaymentMethodResponse setRates(PaymentMethod method, int providerRateBps, int defaultRateBps,
                                                String actor) {
        NexxpayProviderAccount row = rowFor(method);
        row.setProviderRateBps(providerRateBps);
        row.setDefaultRateBps(defaultRateBps);
        row.setUpdatedBy(actor);
        repository.save(row);
        log(actor, AuthAuditService.PAYMENT_RATE_CHANGED, "operator method=" + method + " providerRateBps="
                + providerRateBps + " defaultRateBps=" + defaultRateBps);
        return view(method);
    }

    /** Saves the operator's keys; a field left blank keeps its saved value. */
    @Transactional
    public SystemPaymentMethodResponse setKeys(PaymentMethod method, Map<String, String> submitted, String actor) {
        PaymentProvider provider = requireProvider(method);
        NexxpayProviderAccount row = rowFor(method);
        Map<String, String> saved = row.hasCredentials() ? sealer.open(row) : Map.of();
        sealer.seal(row, ProviderCredentialRules.merge(provider.fields(), saved, submitted));
        row.setCredentialsUpdatedAt(Instant.now());
        row.setUpdatedBy(actor);
        repository.save(row);
        log(actor, AuthAuditService.PAYMENT_CREDENTIALS_SET, "operator method=" + method
                + " fields=" + submitted.keySet().stream().sorted().toList());
        return view(method);
    }

    @Transactional
    public SystemPaymentMethodResponse removeKeys(PaymentMethod method, String actor) {
        repository.findByMethod(method).filter(NexxpayProviderAccount::hasCredentials).ifPresent(row -> {
            row.setCredentialsCiphertext(null);
            row.setCredentialsUpdatedAt(null);
            row.setUpdatedBy(actor);
            repository.save(row);
            log(actor, AuthAuditService.PAYMENT_CREDENTIALS_REMOVED, "operator method=" + method);
        });
        return view(method);
    }

    /** Asks the provider whether the saved keys work; no money moves. */
    @Transactional(readOnly = true)
    public PaymentKeysTestResponse testKeys(PaymentMethod method) {
        PaymentProvider provider = requireProvider(method);
        Map<String, String> values = savedKeys(method).orElse(Map.of());
        return test(provider, new ProviderCredentials(PaymentMode.MANAGED, values));
    }

    /** Runs a provider's key check; an incomplete set is answered without calling it. */
    static PaymentKeysTestResponse test(PaymentProvider provider, ProviderCredentials credentials) {
        if (!ProviderCredentialRules.complete(provider.fields(), credentials.values())) {
            return new PaymentKeysTestResponse(false, "Some required keys are missing");
        }
        String problem = provider.test(credentials);
        return new PaymentKeysTestResponse(problem == null, problem);
    }

    /** Seals one page of the operator's keys with the current encryption key. */
    @Transactional
    public ResealBatch resealKeys(int page, int size) {
        Page<NexxpayProviderAccount> rows = repository.findAll(PageRequest.of(page, size, Sort.by("id")));
        int n = 0;
        for (NexxpayProviderAccount row : rows) {
            if (!row.hasCredentials() || sealer.isCurrent(row)) {
                continue;
            }
            try {
                sealer.reseal(row);
                n++;
            } catch (GeneralSecurityException e) {
                log.warn("NexxPay's {} provider keys do not open with any configured encryption key; "
                        + "the system owner must set them again", row.getMethod());
            }
        }
        return new ResealBatch(n, rows.hasNext());
    }

    private boolean runnable(PaymentMethod method) {
        return properties.sandbox() || gateway.provider(method).isPresent();
    }

    private Optional<Map<String, String>> savedKeys(PaymentMethod method) {
        return repository.findByMethod(method).filter(NexxpayProviderAccount::hasCredentials).map(sealer::open);
    }

    private PaymentProvider requireProvider(PaymentMethod method) {
        return gateway.provider(method).orElseThrow(() ->
                new ConflictException("No " + method + " provider is integrated yet"));
    }

    private NexxpayProviderAccount rowFor(PaymentMethod method) {
        return repository.findByMethod(method).orElseGet(() -> new NexxpayProviderAccount(method));
    }

    private SystemPaymentMethodResponse view(PaymentMethod method) {
        NexxpayProviderAccount row = repository.findByMethod(method).orElse(null);
        PaymentProvider provider = gateway.provider(method).orElse(null);
        Map<String, String> saved = row != null && row.hasCredentials() ? sealer.open(row) : Map.of();
        List<PaymentKeyState> keys = provider == null ? List.of() : provider.fields().stream()
                .map(field -> keyState(field, saved.get(field.key()))).toList();
        return new SystemPaymentMethodResponse(method, describe(provider), row != null && row.isOffered(),
                offers(method), keys, row != null ? row.getCredentialsUpdatedAt() : null, managedReady(method),
                row != null ? row.getProviderRateBps() : 0, row != null ? row.getDefaultRateBps() : 0);
    }

    static @Nullable PaymentProviderResponse describe(@Nullable PaymentProvider provider) {
        return provider == null ? null : new PaymentProviderResponse(provider.id(), provider.name(), provider.fields());
    }

    private static PaymentKeyState keyState(PaymentProviderField field, String value) {
        boolean set = value != null && !value.isBlank();
        return new PaymentKeyState(field.key(), set, set && !field.secret() ? value : null);
    }

    private void log(String actor, String event, String detail) {
        audit.logPersisted(LogLevel.INFO, LogCategory.PAYMENTS, event, actor, null, null, detail);
    }
}
