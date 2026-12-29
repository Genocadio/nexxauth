package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.dto.response.PaymentEventResponse;
import com.nexxserve.nexxauth.dto.response.PaymentSink;
import com.nexxserve.nexxauth.dto.response.SystemPaymentResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentSummaryResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentTotals;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEvent;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.PaymentMapper;
import com.nexxserve.nexxauth.repository.PaymentEventRepository;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every payment on every platform, for the system owner: a filtered list and
 * totals by day, month, platform, organisation, method, provider or sink.
 * Read-only; money columns count succeeded payments.
 */
@Service
public class SystemPayments {

    /** Longest period one summary covers. */
    static final int MAX_DAYS = 400;
    /** Most payments one summary reads; past it, a narrower period is asked for. */
    static final int MAX_ROWS = 500_000;

    public enum GroupBy { DAY, MONTH, PLATFORM, ORGANISATION, METHOD, PROVIDER, SINK }

    /**
     * What to show; null fields do not filter. {@code from}/{@code to} are
     * days in {@code zone}, inclusive.
     */
    public record Filter(@Nullable String platform, @Nullable Long organisationId, @Nullable PaymentMethod method,
                         @Nullable String provider, @Nullable PaymentStatus status, @Nullable PaymentSink sink,
                         @Nullable Boolean sandbox, @Nullable Boolean needsReview, @Nullable LocalDate from,
                         @Nullable LocalDate to, @Nullable String zone) {
    }

    private final EntityManager entityManager;
    private final PlatformRepository platforms;
    private final PaymentEventRepository events;
    private final PaymentMapper mapper;

    public SystemPayments(EntityManager entityManager, PlatformRepository platforms, PaymentEventRepository events,
                          PaymentMapper mapper) {
        this.entityManager = entityManager;
        this.platforms = platforms;
        this.events = events;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<SystemPaymentResponse> list(Filter filter, int page, int size) {
        Where where = where(filter, false);
        int pageSize = Math.clamp(size, 1, PageResponse.MAX_SIZE);
        int pageNumber = Math.max(page, 0);
        TypedQuery<Payment> query = entityManager.createQuery("select p from Payment p join fetch p.organisation o"
                + " left join fetch o.platform pl" + where.jpql + " order by p.createdAt desc, p.id desc", Payment.class);
        TypedQuery<Long> count = entityManager.createQuery("select count(p) from Payment p join p.organisation o"
                + " left join o.platform pl" + where.jpql, Long.class);
        where.params.forEach((name, value) -> {
            query.setParameter(name, value);
            count.setParameter(name, value);
        });
        List<SystemPaymentResponse> content = query.setFirstResult(pageNumber * pageSize).setMaxResults(pageSize)
                .getResultList().stream().map(SystemPayments::view).toList();
        long total = count.getSingleResult();
        return new PageResponse<>(content, new PageResponse.PageInfo(pageNumber, pageSize, total,
                (int) Math.ceil(total / (double) pageSize)));
    }

    @Transactional(readOnly = true)
    public SystemPaymentSummaryResponse summary(Filter filter, GroupBy groupBy) {
        Where where = where(filter, true);
        TypedQuery<Long> count = entityManager.createQuery("select count(p) from Payment p join p.organisation o"
                + " left join o.platform pl" + where.jpql, Long.class);
        where.params.forEach(count::setParameter);
        if (count.getSingleResult() > MAX_ROWS) {
            throw new BadRequestException("Too many payments for one summary: choose a shorter period");
        }
        TypedQuery<Payment> query = entityManager.createQuery("select p from Payment p join fetch p.organisation o"
                + " left join fetch o.platform pl" + where.jpql, Payment.class);
        where.params.forEach(query::setParameter);
        Map<String, Builder> rows = new TreeMap<>();
        Map<String, Builder> totals = new TreeMap<>();
        try (Stream<Payment> payments = query.getResultStream()) {
            payments.forEach(p -> {
                String[] group = group(p, groupBy, where.zone);
                rows.computeIfAbsent(group[0] + "\u0000" + p.getCurrency(),
                        k -> new Builder(group[0], group[1], p.getCurrency())).add(p);
                totals.computeIfAbsent(p.getCurrency(), c -> new Builder("all", "All", c)).add(p);
                entityManager.detach(p);
            });
        }
        Comparator<SystemPaymentTotals> order = switch (groupBy) {
            case DAY, MONTH -> Comparator.comparing(SystemPaymentTotals::key);
            default -> Comparator.comparingLong(SystemPaymentTotals::amountMinor).reversed()
                    .thenComparing(SystemPaymentTotals::label);
        };
        return new SystemPaymentSummaryResponse(groupBy.name(), where.zone.getId(), where.from, where.to,
                totals.values().stream().map(Builder::build).toList(),
                rows.values().stream().map(Builder::build).sorted(order).toList());
    }

    @Transactional(readOnly = true)
    public List<PaymentEventResponse> events(Long paymentId) {
        if (entityManager.find(Payment.class, paymentId) == null) {
            throw ResourceNotFoundException.of("Payment", paymentId);
        }
        return events.findByPaymentIdOrderByCreatedAtAsc(paymentId).stream()
                .sorted(Comparator.comparing(PaymentEvent::getCreatedAt)
                        .thenComparing(event -> event.getStatus().isFinal()))
                .map(mapper::toResponse)
                .toList();
    }

    static SystemPaymentResponse view(Payment p) {
        Organisation organisation = p.getOrganisation();
        Platform platform = organisation.getPlatform();
        Long margin = p.getFeeMinor() == null || p.getProviderFeeMinor() == null ? null
                : p.getFeeMinor() - p.getProviderFeeMinor();
        return new SystemPaymentResponse(p.getId(), p.getCreatedAt(), p.getCompletedAt(),
                platform == null ? null : platform.getSlug(), platform == null ? null : platform.getName(),
                organisation.getId(), organisation.getName(), p.getMethod(), p.getProvider(), p.getMode(),
                sink(p.getMode()), p.getAmountMinor(), p.getCurrency(), p.getStatus(), p.getFailureCode(),
                mask(p.getPayer()), p.getReference(), p.isSandbox(), p.isNeedsReview(), p.getFeeRateBps(),
                p.getFeeMinor(), p.getProviderFeeMinor(), margin, p.getNetMinor());
    }

    static PaymentSink sink(PaymentMode mode) {
        return mode == PaymentMode.BYOK ? PaymentSink.ORGANISATION : PaymentSink.NEXXPAY;
    }

    /** "+250788123456" → "+2507••••3456": enough to recognise, not to reuse. */
    static @Nullable String mask(@Nullable String payer) {
        if (payer == null || payer.length() <= 6) {
            return payer;
        }
        int keep = Math.min(4, payer.length() / 3);
        return payer.substring(0, keep + 1) + "•".repeat(payer.length() - 2 * keep - 1)
                + payer.substring(payer.length() - keep);
    }

    private static String[] group(Payment p, GroupBy groupBy, ZoneId zone) {
        Organisation organisation = p.getOrganisation();
        Platform platform = organisation.getPlatform();
        return switch (groupBy) {
            case DAY -> {
                String day = LocalDate.ofInstant(p.getCreatedAt(), zone).toString();
                yield new String[] {day, day};
            }
            case MONTH -> {
                String month = LocalDate.ofInstant(p.getCreatedAt(), zone).toString().substring(0, 7);
                yield new String[] {month, month};
            }
            case PLATFORM -> platform == null ? new String[] {"-", "No platform"}
                    : new String[] {platform.getSlug(), platform.getName()};
            case ORGANISATION -> new String[] {String.valueOf(organisation.getId()),
                    organisation.getName() + (platform == null ? "" : " · " + platform.getName())};
            case METHOD -> new String[] {p.getMethod().name(), p.getMethod().name()};
            case PROVIDER -> p.getProvider() == null ? new String[] {"-", "Unknown"}
                    : new String[] {p.getProvider(), p.getProvider()};
            case SINK -> new String[] {sink(p.getMode()).name(), sink(p.getMode()).name()};
        };
    }

    /** The JPQL conditions for a filter, and the period it covers. */
    private record Where(String jpql, Map<String, Object> params, ZoneId zone, LocalDate from, LocalDate to) {
    }

    private Where where(Filter f, boolean summary) {
        ZoneId zone = zone(f.zone());
        LocalDate today = LocalDate.now(zone);
        LocalDate to = f.to() != null ? f.to() : today;
        LocalDate from = f.from() != null ? f.from() : to.minusDays(29);
        if (from.isAfter(to)) {
            throw new BadRequestException("from must not be after to");
        }
        if (summary && ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BadRequestException("A summary covers at most " + MAX_DAYS + " days");
        }
        StringBuilder jpql = new StringBuilder(" where p.createdAt >= :from and p.createdAt < :to");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("from", from.atStartOfDay(zone).toInstant());
        params.put("to", to.plusDays(1).atStartOfDay(zone).toInstant());
        add(jpql, params, f.platform(), "pl.id", slug -> platforms.findBySlug(slug)
                .map(Platform::getId).orElseThrow(() -> new BadRequestException("Unknown platform " + slug)));
        add(jpql, params, f.organisationId(), "o.id", Function.identity());
        add(jpql, params, f.method(), "p.method", Function.identity());
        add(jpql, params, f.provider(), "p.provider", Function.identity());
        add(jpql, params, f.status(), "p.status", Function.identity());
        add(jpql, params, f.sink(), "p.mode", sink -> sink == PaymentSink.ORGANISATION ? PaymentMode.BYOK
                : PaymentMode.MANAGED);
        add(jpql, params, f.sandbox(), "p.sandbox", Function.identity());
        add(jpql, params, f.needsReview(), "p.needsReview", Function.identity());
        return new Where(jpql.toString(), params, zone, from, to);
    }

    private static <T> void add(StringBuilder jpql, Map<String, Object> params, @Nullable T value, String path,
                                Function<T, Object> toParam) {
        if (value == null) {
            return;
        }
        String name = "p" + params.size();
        jpql.append(" and ").append(path).append(" = :").append(name);
        params.put(name, toParam.apply(value));
    }

    private static ZoneId zone(@Nullable String zone) {
        if (zone == null || zone.isBlank()) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(zone.strip());
        } catch (DateTimeException e) {
            throw new BadRequestException("Unknown time zone " + zone);
        }
    }

    /** Adds payments up for one group and currency. */
    private static final class Builder {
        private final String key;
        private final String label;
        private final String currency;
        private long payments;
        private long succeeded;
        private long failed;
        private long pending;
        private long expired;
        private long amount;
        private long collected;
        private long fee;
        private long providerFee;
        private long owed;

        Builder(String key, String label, String currency) {
            this.key = key;
            this.label = label;
            this.currency = currency;
        }

        void add(Payment p) {
            payments++;
            switch (p.getStatus()) {
                case SUCCEEDED -> succeeded++;
                case FAILED -> failed++;
                case PENDING -> pending++;
                case EXPIRED -> expired++;
            }
            if (p.getStatus() != PaymentStatus.SUCCEEDED) {
                return;
            }
            amount += p.getAmountMinor();
            if (p.getMode() == PaymentMode.MANAGED) {
                collected += p.getAmountMinor();
                fee += p.getFeeMinor() == null ? 0 : p.getFeeMinor();
                providerFee += p.getProviderFeeMinor() == null ? 0 : p.getProviderFeeMinor();
                owed += p.getNetMinor() == null ? p.getAmountMinor() : p.getNetMinor();
            }
        }

        SystemPaymentTotals build() {
            return new SystemPaymentTotals(key, label, currency.toUpperCase(Locale.ROOT), payments, succeeded, failed,
                    pending, expired, amount, collected, fee, providerFee, fee - providerFee, owed);
        }
    }
}
