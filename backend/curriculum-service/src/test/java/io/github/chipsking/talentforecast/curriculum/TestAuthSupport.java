package io.github.chipsking.talentforecast.curriculum;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class TestAuthSupport {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    TestAuthSupport(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    String createBearerToken(String jwtSecret, long userId, List<String> roleCodes, List<String> permissionCodes) {
        String sid = "test-sid-" + UUID.randomUUID();
        Instant exp = Instant.now().plusSeconds(600);
        try {
            Map<String, Object> session = new LinkedHashMap<>();
            session.put("sessionId", sid);
            session.put("userId", userId);
            session.put("accountKey", "test_user_" + userId);
            session.put("displayName", "测试用户" + userId);
            session.put("credentialVersion", 1L);
            session.put("roleCodes", roleCodes);
            session.put("permissionCodes", permissionCodes);
            session.put("dataScopes", List.of());
            session.put("expiresAt", exp.toString());
            redisTemplate.opsForValue().set("auth:session:" + sid, objectMapper.writeValueAsString(session));

            Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
            String hdr = enc.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            Map<String, Object> claims = Map.of(
                    "sub", String.valueOf(userId),
                    "sid", sid,
                    "ver", 1L,
                    "iat", Instant.now().getEpochSecond(),
                    "exp", exp.getEpochSecond()
            );
            String payload = enc.encodeToString(objectMapper.writeValueAsBytes(claims));
            String input = hdr + "." + payload;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return input + "." + enc.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to create test token", ex);
        }
    }

    HttpHeaders bearerHeaders(String jwtSecret, long userId, List<String> roles, List<String> permissions) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(createBearerToken(jwtSecret, userId, roles, permissions));
        return headers;
    }
}
