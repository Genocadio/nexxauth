package com.nexxserve.nexxauth.service.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

class NexxnotifyRelayTest {

    private static Map<String, Object> refused(HttpStatus status) {
        throw HttpClientErrorException.create(status, status.getReasonPhrase(), null,
                "{\"error\":\"x\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    @Test
    void aRefusalOfNexxauthsCredentialsIsNotPassedOnAsAConsole401Or403() {
        assertThatThrownBy(() -> NexxnotifyRelay.relay(() -> refused(HttpStatus.UNAUTHORIZED)))
                .isInstanceOf(ServiceUnavailableException.class).hasMessage(NexxnotifyRelay.CREDENTIALS_REFUSED);
        assertThatThrownBy(() -> NexxnotifyRelay.relay(() -> refused(HttpStatus.FORBIDDEN)))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void otherRefusalsArePassedOnSoTheConsoleShowsWhy() {
        var response = NexxnotifyRelay.relay(() -> refused(HttpStatus.BAD_REQUEST));
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isEqualTo("{\"error\":\"x\"}");
    }

    @Test
    void anUnreachableNexxnotifyIsA503() {
        assertThatThrownBy(() -> NexxnotifyRelay.relay(() -> { throw new ResourceAccessException("down"); }))
                .isInstanceOf(ServiceUnavailableException.class).hasMessage("NexxNotify could not be reached");
    }
}
