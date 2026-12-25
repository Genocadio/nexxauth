package com.nexxserve.nexxauth.security.web;

import com.nexxserve.nexxauth.util.ClientIps;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** A client cannot choose its own country: only the operator's edge header counts. */
class TrustedCountryFilterTest {

    @Test
    void withoutAConfiguredHeaderNoCountryHeaderIsTrusted() throws Exception {
        MockHttpServletRequest request = request("CF-IPCountry", "RW");
        request.addHeader("X-Country-Code", "US");
        new TrustedCountryFilter("").doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(ClientIps.resolveCountry(request)).isNull();
    }

    @Test
    void onlyTheConfiguredHeaderIsRead() throws Exception {
        MockHttpServletRequest request = request("CF-IPCountry", "rw");
        request.addHeader("X-Country-Code", "US");
        new TrustedCountryFilter("CF-IPCountry").doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(ClientIps.resolveCountry(request)).isEqualTo("RW");
    }

    @Test
    void unknownOrMalformedValuesAreIgnored() throws Exception {
        for (String value : new String[]{"XX", "Rwanda", "R1"}) {
            MockHttpServletRequest request = request("CF-IPCountry", value);
            new TrustedCountryFilter("CF-IPCountry").doFilter(request, new MockHttpServletResponse(),
                    new MockFilterChain());
            assertThat(ClientIps.resolveCountry(request)).as(value).isNull();
        }
    }

    private static MockHttpServletRequest request(String header, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/p/auth/login");
        request.addHeader(header, value);
        return request;
    }
}
