package io.github.chipsking.talentforecast.curriculum.domain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

@Component
public class CurriculumGatewaySignatureCodec {

    private static final long MAX_SKEW_SECONDS = 300L;
    private final byte[] signingSecret;

    public CurriculumGatewaySignatureCodec(@Value("${app.security.gateway-signing-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Gateway signing secret must not be blank");
        }
        this.signingSecret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean verify(String userId, String sessionId, String roles, String permissions,
                          String timestamp, String requestId, String signature) {
        if (userId == null || userId.isBlank() || sessionId == null || sessionId.isBlank()
                || timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException ex) {
            return false;
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > MAX_SKEW_SECONDS) {
            return false;
        }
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
            mac.init(new SecretKeySpec(signingSecret, "HmacSHA256"));
            String expected = Base64.getEncoder().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return false;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
