package io.github.chipsking.talentforecast.curriculum.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

@Component
public class CurriculumJwtCodec {

    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final byte[] secretBytes;
    private final ObjectMapper objectMapper;

    public CurriculumJwtCodec(@Value("${app.security.jwt-secret}") String secret, ObjectMapper objectMapper) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    public VerifiedClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "缺少或无效的认证令牌");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌格式无效");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] expected = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
            byte[] actual = B64_DEC.decode(parts[2]);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌签名校验失败");
            }
            Map<String, Object> header = objectMapper.readValue(B64_DEC.decode(parts[0]), new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg"))) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "不支持的令牌算法");
            }
            Map<String, Object> payload = objectMapper.readValue(B64_DEC.decode(parts[1]), new TypeReference<>() {});
            long sub = Long.parseLong(String.valueOf(payload.get("sub")));
            String sid = String.valueOf(payload.get("sid"));
            long ver = Long.parseLong(String.valueOf(payload.get("ver")));
            long exp = Long.parseLong(String.valueOf(payload.get("exp")));
            if (sid.isBlank() || Instant.now().getEpochSecond() >= exp) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "TOKEN_EXPIRED", "认证令牌已过期");
            }
            return new VerifiedClaims(sub, sid, ver);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌无效");
        }
    }

    public record VerifiedClaims(long userId, String sessionId, long credentialVersion) {
    }
}
