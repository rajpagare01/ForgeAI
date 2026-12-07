package com.forgeai.identity.infrastructure.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenEncryptorTest {

    @Test
    @DisplayName("TokenEncryptor fails fast in non-test profiles when keyMaterial is blank or < 32 chars")
    void failsFastInNonTestProfilesWhenKeyMissingOrShort() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        assertThatThrownBy(() -> new TokenEncryptor("", prodEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");

        assertThatThrownBy(() -> new TokenEncryptor("short-key-under-32-chars", prodEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");

        assertThatThrownBy(() -> new TokenEncryptor("   ", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("TokenEncryptor encrypts and decrypts cleanly with 32+ char keyMaterial")
    void roundTripWithValidKey() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        TokenEncryptor encryptor = new TokenEncryptor("forgeai-prod-encryption-key-material-32bytes", prodEnv);
        String encrypted = encryptor.encrypt("gho_secret_token_value");

        assertThat(encrypted).isNotBlank().isNotEqualTo("gho_secret_token_value");
        assertThat(encryptor.decrypt(encrypted)).isEqualTo("gho_secret_token_value");
    }

    @Test
    @DisplayName("SecurityConfig constant-time secret validator rejects static 'attested' and mismatched values")
    void constantTimeInternalSecretValidation() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        assertThat(SecurityConfig.isValidInternalSecret("prod-secret-value", "prod-secret-value")).isTrue();
        assertThat(SecurityConfig.isValidInternalSecret("prod-secret-value", "attested")).isFalse();
        assertThat(SecurityConfig.isValidInternalSecret("prod-secret-value", "PROD-SECRET-VALUE")).isFalse();
        assertThat(SecurityConfig.isValidInternalSecret("", "anything")).isFalse();
    }
}
