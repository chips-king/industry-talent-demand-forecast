package io.github.chipsking.talentforecast.gateway.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

@Component
public class GatewayJwtCodec {

    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final byte[] secretBytes;
    private final ObjectMapper objectMapper;

    public GatewayJwtCodec(@Value("${app.security.jwt-secret}") String secret, ObjectMapper objectMapper) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    public VerifiedClaims verify(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] expectedSig = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
            byte[] actualSig = B64_DEC.decode(parts[2]);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return null;
            }
            Map<String, Object> header = objectMapper.readValue(B64_DEC.decode(parts[0]), new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg"))) {
                return null;
            }
            Map<String, Object> payload = objectMapper.readValue(B64_DEC.decode(parts[1]), new TypeReference<>() {});
            Object subObj = payload.get("sub");
            Object sidObj = payload.get("sid");
            Object verObj = payload.get("ver");
            Object expObj = payload.get("exp");
            if (subObj == null || sidObj == null || verObj == null || expObj == null) {
                return null;
            }
            long userId = Long.parseLong(subObj.toString());
            String sid = sidObj.toString();
            long ver = Long.parseLong(verObj.toString());
            long exp = Long.parseLong(expObj.toString());
            if (sid.isBlank() || Instant.now().getEpochSecond() >= exp) {
                return null;
            }
            return new VerifiedClaims(userId, sid, ver);
        } catch (Exception ex) {
            return null;
        }
    }

    public record VerifiedClaims(long userId, String sessionId, long credentialVersion) {
    }
}
