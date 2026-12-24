package com.nexxserve.nexxauth.security.jwt;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenKeysTest {

    private static final String STRONG = "c2VjcmV0LXNlY3JldC1zZWNyZXQtc2VjcmV0LXNlY3JldC1zZWNyZXQtMTIzNA==";

    private static JwtProperties props(String secret) {
        return new JwtProperties(secret, "nexxauth", Duration.ofMinutes(15), Duration.ofDays(7));
    }

    @Test
    void prodRefusesThePublicDevelopmentSecret() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatThrownBy(() -> new TokenKeys(props(TokenKeys.DEV_SECRET), prod))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("development default");
    }

    @Test
    void shortOrMissingSecretsAreRefused() {
        assertThatThrownBy(() -> new TokenKeys(props("c2hvcnQ="), new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TokenKeys(props(""), new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void eachTokenTypeHasItsOwnKey() {
        TokenKeys keys = new TokenKeys(props(STRONG), new MockEnvironment());
        assertThat(keys.actionTokenKey().getEncoded()).isNotEqualTo(keys.platformAccessKey().getEncoded());
        assertThat(keys.loginChallengeKey().getEncoded()).isNotEqualTo(keys.actionTokenKey().getEncoded());
        assertThat(keys.loginChallengeKey().getEncoded()).isNotEqualTo(keys.platformAccessKey().getEncoded());
    }
}
