package io.github.chipsking.talentforecast.ai.infrastructure.security;

import io.github.chipsking.talentforecast.ai.domain.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public class ApiKeyCipher {

    private static final String CIPHER_PREFIX = "v1:";
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final byte[] AAD = "ai_db.model_config_version:api_key:v1".getBytes(StandardCharsets.UTF_8);

    private final SecretKey secretKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public ApiKeyCipher(@Value("${app.llm.encryption-key:}") String masterSecret) {
        if (masterSecret == null || masterSecret.trim().length() < 16) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "ENCRYPTION_KEY_INVALID",
                    "模型密钥加密主密钥未配置或长度不足（至少 16 字符）"
            );
        }
        try {
            byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest(masterSecret.trim().getBytes(StandardCharsets.UTF_8));
            this.secretKey = new SecretKeySpec(keyBytes, "AES");
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "ENCRYPTION_KEY_INVALID", "初始化模型密钥加密器失败", ex);
        }
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_API_KEY", "API Key 不能为空");
        }
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] encrypted = cipher.doFinal(plaintext.trim().getBytes(StandardCharsets.UTF_8));

            byte[] payload = new byte[GCM_IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, payload, 0, GCM_IV_BYTES);
            System.arraycopy(encrypted, 0, payload, GCM_IV_BYTES, encrypted.length);
            return CIPHER_PREFIX + Base64.getEncoder().encodeToString(payload);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "MODEL_SECRET_ENCRYPT_FAILED", "模型 API Key 加密失败");
        }
    }

    public String decrypt(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        if (!encoded.startsWith(CIPHER_PREFIX)) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "MODEL_SECRET_DECRYPT_FAILED",
                    "模型 API Key 密文解密失败，请检查加密主密钥或重新配置密钥"
            );
        }
        try {
            byte[] payload = Base64.getDecoder().decode(encoded.substring(CIPHER_PREFIX.length()));
            if (payload.length <= GCM_IV_BYTES + (GCM_TAG_BITS / 8)) {
                throw new IllegalArgumentException("Malformed ciphertext payload length");
            }
            byte[] iv = new byte[GCM_IV_BYTES];
            byte[] ciphertext = new byte[payload.length - GCM_IV_BYTES];
            System.arraycopy(payload, 0, iv, 0, GCM_IV_BYTES);
            System.arraycopy(payload, GCM_IV_BYTES, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "MODEL_SECRET_DECRYPT_FAILED",
                    "模型 API Key 密文解密失败，请检查加密主密钥或重新配置密钥"
            );
        }
    }

    public static String mask(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return null;
        }
        String trimmed = plaintext.trim();
        int len = trimmed.length();
        if (len <= 4) {
            return "****";
        }
        if (len <= 8) {
            return trimmed.charAt(0) + "****" + trimmed.substring(len - 2);
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(len - 4);
    }
}
