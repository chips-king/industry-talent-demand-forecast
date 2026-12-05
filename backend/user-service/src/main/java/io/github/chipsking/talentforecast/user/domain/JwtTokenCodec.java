package io.github.chipsking.talentforecast.user.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 标准三段式 HMAC-SHA256 JWT 签发与验签器。
 */
@Component
public class JwtTokenCodec {

    private static final String HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final byte[] secretBytes;
    private final long ttlSeconds;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public JwtTokenCodec(
            @Value("${app.security.jwt-secret}") String secret,
            @Value("${app.security.jwt-ttl-seconds:86400}") long ttlSeconds,
            ObjectMapper objectMapper) {
        this(secret, ttlSeconds, objectMapper, Clock.systemUTC());
    }

    JwtTokenCodec(String secret, long ttlSeconds, ObjectMapper objectMapper, Clock clock) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = ttlSeconds;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public IssuedToken issue(long userId, String sessionId, long credentialVersion) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", String.valueOf(userId));
        claims.put("sid", sessionId);
        claims.put("ver", credentialVersion);
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", expiresAt.getEpochSecond());

        try {
            String payloadB64 = B64_ENC.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = HEADER_B64 + "." + payloadB64;
            String sigB64 = sign(signingInput);
            return new IssuedToken(signingInput + "." + sigB64, expiresAt);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to issue JWT", ex);
        }
    }

    public VerifiedClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "缺少或无效的认证令牌");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌格式无效");
        }
        String signingInput = parts[0] + "." + parts[1];
        byte[] expectedSig = signBytes(signingInput);
        byte[] actualSig;
        try {
            actualSig = B64_DEC.decode(parts[2]);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌签名编码无效");
        }
        if (!MessageDigest.isEqual(expectedSig, actualSig)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌签名校验失败");
        }

        try {
            byte[] headerBytes = B64_DEC.decode(parts[0]);
            Map<String, Object> header = objectMapper.readValue(headerBytes, new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg"))) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "不支持的令牌签名算法");
            }
            byte[] payloadBytes = B64_DEC.decode(parts[1]);
            Map<String, Object> payload = objectMapper.readValue(payloadBytes, new TypeReference<>() {});
            String sub = asNonBlankString(payload.get("sub"));
            String sid = asNonBlankString(payload.get("sid"));
            long ver = asLong(payload.get("ver"));
            long exp = asLong(payload.get("exp"));

            if (Instant.now(clock).getEpochSecond() >= exp) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "TOKEN_EXPIRED", "认证令牌已过期，请重新登录");
            }
            return new VerifiedClaims(Long.parseLong(sub), sid, ver, Instant.ofEpochSecond(exp));
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌载荷无效");
        }
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    private String sign(String signingInput) {
        return B64_ENC.encodeToString(signBytes(signingInput));
    }

    private byte[] signBytes(String signingInput) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 failure", ex);
        }
    }

    private static String asNonBlankString(Object v) {
        if (v == null || v.toString().isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌缺少必要声明");
        }
        return v.toString();
    }

    private static long asLong(Object v) {
        if (v instanceof Number num) {
            return num.longValue();
        }
        if (v instanceof String s) {
            return Long.parseLong(s);
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌数值声明无效");
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }

    public record VerifiedClaims(long userId, String sessionId, long credentialVersion, Instant expiresAt) {
    }
}
