package com.nexxserve.nexxauth.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IpNetworksTest {

    @Test
    void exactMatchesTheSameAddressInAnySpelling() {
        assertTrue(IpNetworks.sameAddress("203.0.113.5", "203.0.113.5"));
        assertTrue(IpNetworks.sameAddress("2001:db8::1", "2001:0db8:0:0:0:0:0:1"));
        assertTrue(IpNetworks.sameAddress("::ffff:203.0.113.5", "203.0.113.5"));
        assertFalse(IpNetworks.sameAddress("203.0.113.5", "203.0.113.6"));
        assertFalse(IpNetworks.sameAddress("203.0.113.5", null));
    }

    @Test
    void networkMatchesAnIpv4Slash24AndAnIpv6Slash64() {
        assertTrue(IpNetworks.sameNetwork("203.0.113.5", "203.0.113.200"));
        assertFalse(IpNetworks.sameNetwork("203.0.113.5", "203.0.114.5"));
        assertTrue(IpNetworks.sameNetwork("2001:db8:1:2::1", "2001:db8:1:2:ffff::9"));
        assertFalse(IpNetworks.sameNetwork("2001:db8:1:2::1", "2001:db8:1:3::1"));
        assertFalse(IpNetworks.sameNetwork("203.0.113.5", "2001:db8::1"));
    }

    @Test
    void neverResolvesAHostName() {
        assertFalse(IpNetworks.sameAddress("example.com", "203.0.113.5"));
        assertTrue(IpNetworks.sameAddress("example.com", "example.com"));
    }
}
