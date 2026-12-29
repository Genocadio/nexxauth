package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.response.PaymentProviderField;
import com.nexxserve.nexxauth.exception.BadRequestException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Checks keys against what a provider asks for, the same way for the
 * operator's and for a tenant's: only known fields, every required one
 * present (from the new values, what was saved, or the default), and choices
 * among their options.
 */
public final class ProviderCredentialRules {

    private static final int MAX_VALUE_LENGTH = 4000;

    private ProviderCredentialRules() {
    }

    /**
     * The values to save: {@code submitted} over {@code saved}, then defaults.
     * A field sent blank keeps what was saved, so a console can leave secrets
     * it never shows empty.
     *
     * @throws BadRequestException naming what is wrong
     */
    public static Map<String, String> merge(List<PaymentProviderField> fields, Map<String, String> saved,
                                            Map<String, String> submitted) {
        Set<String> known = fields.stream().map(PaymentProviderField::key).collect(Collectors.toSet());
        Set<String> unknown = new TreeSet<>(submitted.keySet());
        unknown.removeAll(known);
        if (!unknown.isEmpty()) {
            throw new BadRequestException("Unknown fields " + unknown + "; this provider takes "
                    + fields.stream().map(PaymentProviderField::key).toList());
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (PaymentProviderField field : fields) {
            String value = blankToNull(submitted.get(field.key()));
            if (value == null) {
                value = blankToNull(saved.get(field.key()));
            }
            if (value == null) {
                value = field.defaultValue();
            }
            if (value == null) {
                if (field.required()) {
                    throw new BadRequestException(field.label() + " is required");
                }
                continue;
            }
            if (value.length() > MAX_VALUE_LENGTH) {
                throw new BadRequestException(field.label() + " is too long");
            }
            if (!field.options().isEmpty() && !field.options().contains(value)) {
                throw new BadRequestException(field.label() + " must be one of " + field.options());
            }
            if (field.pattern() != null && !value.matches(field.pattern())) {
                throw new BadRequestException(field.label() + " is not in the expected format");
            }
            values.put(field.key(), value);
        }
        return values;
    }

    /** Every required field has a value: the keys are complete enough to try. */
    public static boolean complete(List<PaymentProviderField> fields, Map<String, String> values) {
        return fields.stream().filter(PaymentProviderField::required)
                .allMatch(field -> blankToNull(values.get(field.key())) != null);
    }

    /**
     * The value as typed, without what a copy from a provider's portal can add
     * unseen: invisible format characters (zero-width spaces) anywhere, and any
     * kind of space (non-breaking included) at either end.
     */
    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String clean = value.replaceAll("\\p{Cf}", "").replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
        return clean.isEmpty() ? null : clean;
    }
}
