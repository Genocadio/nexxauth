package com.nexxserve.nexxauth.service.webhook;

import org.junit.jupiter.api.Test;

import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tenants' receivers are only ever connected to at public addresses. */
class PublicAddressDnsResolverTest {

    private final PublicAddressDnsResolver resolver = new PublicAddressDnsResolver();

    @Test
    void internalHostsAreRefusedAtConnectTime() {
        for (String host : new String[]{"127.0.0.1", "localhost", "169.254.169.254", "10.1.2.3", "::1"}) {
            assertThatThrownBy(() -> resolver.resolve(host)).as(host).isInstanceOf(UnknownHostException.class);
        }
    }

    @Test
    void publicAddressesAreConnectedToAsResolved() throws Exception {
        assertThat(resolver.resolve("93.184.216.34")).extracting(java.net.InetAddress::getHostAddress)
                .containsExactly("93.184.216.34");
    }
}
