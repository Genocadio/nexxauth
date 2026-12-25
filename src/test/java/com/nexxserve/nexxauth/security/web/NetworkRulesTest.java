package com.nexxserve.nexxauth.security.web;

import com.nexxserve.nexxauth.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NetworkRulesTest {

    @Test
    void validListsAreStoredInOneForm() {
        assertThat(NetworkRules.ipRules(" 10.0.0.0/8,\n1.2.3.4  ::1 ", "f"))
                .isEqualTo("10.0.0.0/8,1.2.3.4,0:0:0:0:0:0:0:1");
        assertThat(NetworkRules.ipRules("  ", "f")).isNull();
        assertThat(NetworkRules.countries("rw, KE,rw", "f")).isEqualTo("RW,KE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"example.com", "localhost", "300.1.1.1", "10.0.0.0/33", "10.0.0.0/", "::1/129",
            "01.2.3.4", "10.0.0.0/8/1", "1.2.3"})
    void anythingButALiteralAddressOrRangeIsRefused(String entry) {
        assertThatThrownBy(() -> NetworkRules.ipRules("1.1.1.1," + entry, "ipAllowlist"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("ipAllowlist")
                .hasMessageContaining(entry);
    }

    @Test
    void unknownCountriesAndOversizedListsAreRefused() {
        assertThatThrownBy(() -> NetworkRules.countries("RW,ZZ", "allowedCountries"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("ZZ");
        assertThatThrownBy(() -> NetworkRules.ipRules("1.1.1.1,".repeat(NetworkRules.MAX_ENTRIES + 1), "f"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void matchingCoversRangesOfBothFamilies() {
        String rules = "10.0.0.0/8,192.168.1.7,2001:db8::/32";
        assertThat(NetworkRules.anyIpMatches("10.200.3.4", rules)).isTrue();
        assertThat(NetworkRules.anyIpMatches("192.168.1.7", rules)).isTrue();
        assertThat(NetworkRules.anyIpMatches("2001:db8:1::5", rules)).isTrue();
        assertThat(NetworkRules.anyIpMatches("11.0.0.1", rules)).isFalse();
        assertThat(NetworkRules.anyIpMatches("192.168.1.8", rules)).isFalse();
        assertThat(NetworkRules.anyIpMatches("172.16.5.4", "172.16.0.0/12")).isTrue();
        assertThat(NetworkRules.anyIpMatches("172.32.0.1", "172.16.0.0/12")).isFalse();
    }

    @Test
    void storedEntriesThatNoLongerParseNeverMatchAndNeverResolve() {
        // older rows were saved unchecked: a host name must not trigger a DNS lookup
        assertThat(NetworkRules.anyIpMatches("93.184.216.34", "example.com")).isFalse();
        assertThat(NetworkRules.anyIpMatches("not-an-ip", "0.0.0.0/0")).isFalse();
    }
}
