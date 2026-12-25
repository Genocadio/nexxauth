package com.nexxserve.nexxauth.security.jwt;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Both encryption-key settings are wired to the environment variables the docs name. */
class EncryptionKeySettingsTest {

    @Test
    void encryptionKeysAreReadFromTheDocumentedEnvironmentVariables() throws Exception {
        Properties properties = PropertiesLoaderUtils.loadProperties(new FileSystemResource("src/main/resources/application.properties"));
        assertThat(properties.getProperty("app.signing-keys.encryption-key"))
                .isEqualTo("${SIGNING_KEY_ENCRYPTION_KEY:}");
        assertThat(properties.getProperty("app.signing-keys.previous-encryption-keys"))
                .isEqualTo("${SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS:}");
    }
}
