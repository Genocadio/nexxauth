package com.nexxserve.nexxauth.util;

import com.nexxserve.nexxauth.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhonesTest {

    @Test
    void everySpellingOfAnInternationalNumberIsTheSameE164Value() {
        assertThat(Phones.normalize("+250 788 123 456")).isEqualTo("+250788123456");
        assertThat(Phones.normalize("+250-788-123-456")).isEqualTo("+250788123456");
        assertThat(Phones.normalize("00250788123456")).isEqualTo("+250788123456");
        assertThat(Phones.normalize("+1 (555) 123-4567")).isEqualTo("+15551234567");
    }

    @Test
    void numbersWithoutCountryCodeAreOnlyStrippedForLookup() {
        assertThat(Phones.normalize("0788 123 456")).isEqualTo("0788123456");
    }

    @Test
    void savingRequiresAnInternationalNumber() {
        assertThat(Phones.requireInternational("+250 788 123 456")).isEqualTo("+250788123456");
        assertThatThrownBy(() -> Phones.requireInternational("0788123456"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Phones.requireInternational("+000000000"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Phones.requireInternational("not a phone"))
                .isInstanceOf(BadRequestException.class);
    }
}
