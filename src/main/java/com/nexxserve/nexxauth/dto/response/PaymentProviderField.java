package com.nexxserve.nexxauth.dto.response;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One key a payment provider needs, so a console can ask for exactly these
 * and nothing else. Secret values are never returned once saved.
 *
 * @param key          the name the value is saved under
 * @param label        what to call it on screen
 * @param secret       never shown again once saved (an input of type password)
 * @param required     the provider cannot run without it
 * @param defaultValue used when nothing is given
 * @param options      when not empty, the value must be one of these
 * @param pattern      when given, a regular expression the whole value must match
 * @param help         where to find it, or what it means
 */
public record PaymentProviderField(String key, String label, boolean secret, boolean required,
                                   @Nullable String defaultValue, List<String> options, @Nullable String pattern,
                                   @Nullable String help) {

    public PaymentProviderField {
        options = options == null ? List.of() : List.copyOf(options);
    }

    public static PaymentProviderField secret(String key, String label, String help) {
        return new PaymentProviderField(key, label, true, true, null, List.of(), null, help);
    }

    public static PaymentProviderField text(String key, String label, @Nullable String defaultValue,
                                            @Nullable String pattern, String help) {
        return new PaymentProviderField(key, label, false, true, defaultValue, List.of(), pattern, help);
    }

    public static PaymentProviderField choice(String key, String label, List<String> options, String help) {
        return new PaymentProviderField(key, label, false, true, options.getFirst(), options, null, help);
    }
}
