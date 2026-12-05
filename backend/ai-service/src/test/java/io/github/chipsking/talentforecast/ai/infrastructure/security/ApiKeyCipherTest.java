package io.github.chipsking.talentforecast.ai.infrastructure.security;

import io.github.chipsking.talentforecast.ai.domain.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiKeyCipherTest {

    private static final String TEST_MASTER_KEY = "unit-test-master-key-minimum-32-bytes";

    @Test
    void ac04ShouldEncryptWithRandomIvAndDecryptRoundTrip() {
        ApiKeyCipher cipher = new ApiKeyCipher(TEST_MASTER_KEY);
        String plaintext = "sk-live-secret-987654321";

        String c1 = cipher.encrypt(plaintext);
        String c2 = cipher.encrypt(plaintext);

        assertThat(c1).startsWith("v1:");
        assertThat(c2).startsWith("v1:");
        assertThat(c1).isNotEqualTo(c2);
        assertThat(c1).doesNotContain(plaintext);
        assertThat(cipher.decrypt(c1)).isEqualTo(plaintext);
        assertThat(cipher.decrypt(c2)).isEqualTo(plaintext);
    }

    @Test
    void ac04ShouldFailFastOnTamperedCiphertextOrWrongMasterKeyOrInvalidMasterKey() {
        ApiKeyCipher cipher = new ApiKeyCipher(TEST_MASTER_KEY);
        String plaintext = "sk-live-secret-987654321";
        String encoded = cipher.encrypt(plaintext);

        // Tamper last char
        char lastChar = encoded.charAt(encoded.length() - 1);
        String tampered = encoded.substring(0, encoded.length() - 1) + (lastChar == 'A' ? 'B' : 'A');

        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(apiEx.getErrorCode()).isEqualTo("MODEL_SECRET_DECRYPT_FAILED");
                    assertThat(apiEx.getMessage()).doesNotContain(plaintext).doesNotContain(tampered);
                });

        // Wrong master key
        ApiKeyCipher otherCipher = new ApiKeyCipher("another-different-master-key-32-bytes");
        assertThatThrownBy(() -> otherCipher.decrypt(encoded))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(apiEx.getErrorCode()).isEqualTo("MODEL_SECRET_DECRYPT_FAILED");
                    assertThat(apiEx.getMessage()).doesNotContain(plaintext).doesNotContain(encoded);
                });

        // Invalid master key (<16 chars or blank)
        assertThatThrownBy(() -> new ApiKeyCipher(""))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(apiEx.getErrorCode()).isEqualTo("ENCRYPTION_KEY_INVALID");
                });

        assertThatThrownBy(() -> new ApiKeyCipher("too-short-key"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(apiEx.getErrorCode()).isEqualTo("ENCRYPTION_KEY_INVALID");
                });
    }

    @Test
    void ac04ShouldMaskApiKeyForDisplaySafely() {
        assertThat(ApiKeyCipher.mask("sk-live-secret-987654321")).isEqualTo("sk-****4321");
        assertThat(ApiKeyCipher.mask("abcd")).isEqualTo("****");
        assertThat(ApiKeyCipher.mask("123456")).isEqualTo("1****56");
    }
}
