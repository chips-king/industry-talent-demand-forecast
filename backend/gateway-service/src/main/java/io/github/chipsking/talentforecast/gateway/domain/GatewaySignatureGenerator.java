package io.github.chipsking.talentforecast.gateway.domain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
public class GatewaySignatureGenerator {

    private final byte[] secretBytes;

    public GatewaySignatureGenerator(@Value("${app.security.gateway-signing-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Gateway signing secret must not be blank");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String sign(String userId, String sessionId, String roles, String permissions, String timestamp, String requestId) {
        String payload = String.join("|",
                nullToEmpty(userId),
                nullToEmpty(sessionId),
                nullToEmpty(roles),
                nullToEmpty(permissions),
                nullToEmpty(timestamp),
                nullToEmpty(requestId)
        );
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign gateway headers", ex);
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
