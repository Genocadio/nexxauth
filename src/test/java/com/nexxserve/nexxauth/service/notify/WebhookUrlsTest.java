package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookUrlsTest {

    @Test
    void acceptsPublicHttpsOnly() {
        assertThat(WebhookUrls.validate(" https://hooks.example.com/x ")).isEqualTo("https://hooks.example.com/x");
        for (String bad : new String[]{"http://example.com", "https://localhost", "https://db.internal/x",
                "https://u:p@example.com", "ftp://example.com"}) {
            assertThatThrownBy(() -> WebhookUrls.validate(bad)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void internalAddressesAreNotPublic() throws Exception {
        for (String internal : new String[]{"127.0.0.1", "10.0.0.5", "172.16.3.4", "192.168.1.1",
                "169.254.169.254", "100.64.0.1", "0.0.0.0", "::1", "fd00::1"}) {
            assertThat(WebhookUrls.isPublic(InetAddress.getByName(internal))).as(internal).isFalse();
        }
        assertThat(WebhookUrls.isPublic(InetAddress.getByName("93.184.216.34"))).isTrue();
        assertThat(WebhookUrls.resolvesToPublicAddress("https://127.0.0.1/hook")).isFalse();
    }
}
