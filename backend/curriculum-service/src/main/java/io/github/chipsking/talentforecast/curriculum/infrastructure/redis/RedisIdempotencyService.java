package io.github.chipsking.talentforecast.curriculum.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * 基于 Redis SETNX 的接口幂等控制（D-08，默认 TTL 10 分钟）。
 */
@Service
public class RedisIdempotencyService {

    private static final Duration LOCK_TTL = Duration.ofMinutes(10);
    private static final String KEY_PREFIX = "idempotency:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisIdempotencyService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public <T> T executeIdempotent(String scope, long userId, String idempotencyKey,
                                   String requestDigestSource, Class<T> responseType, Supplier<T> action) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return action.get();
        }
        String redisKey = KEY_PREFIX + scope + ":" + userId + ":" + idempotencyKey.trim();
        String requestHash = sha256Hex(requestDigestSource);
        String pendingValue = "PENDING|" + requestHash;

        Boolean acquired;
        try {
            acquired = redisTemplate.opsForValue().setIfAbsent(redisKey, pendingValue, LOCK_TTL);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IDEMPOTENCY_STORE_UNAVAILABLE", "幂等控制存储不可用", ex);
        }

        if (!Boolean.TRUE.equals(acquired)) {
            return resolveExisting(redisKey, requestHash, responseType);
        }

        try {
            T result = action.get();
            String json = objectMapper.writeValueAsString(result);
            redisTemplate.opsForValue().set(redisKey, "DONE|" + requestHash + "|" + json, LOCK_TTL);
            return result;
        } catch (RuntimeException ex) {
            safeDelete(redisKey);
            throw ex;
        } catch (Exception ex) {
            safeDelete(redisKey);
            throw new IllegalStateException("Failed to serialize idempotent response", ex);
        }
    }

    private <T> T resolveExisting(String redisKey, String requestHash, Class<T> responseType) {
        String existing;
        try {
            existing = redisTemplate.opsForValue().get(redisKey);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IDEMPOTENCY_STORE_UNAVAILABLE", "幂等控制存储不可用", ex);
        }
        if (existing == null || existing.isBlank()) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "请求正在处理或发生幂等冲突，请重试");
        }
        if (existing.startsWith("PENDING|")) {
            String storedHash = existing.substring("PENDING|".length());
            if (!storedHash.equals(requestHash)) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同的 Idempotency-Key 不能用于不同请求参数");
            }
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", "相同请求正在处理中，请稍后查询");
        }
        if (existing.startsWith("DONE|")) {
            int secondPipe = existing.indexOf('|', "DONE|".length());
            String storedHash = existing.substring("DONE|".length(), secondPipe);
            if (!storedHash.equals(requestHash)) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "相同的 Idempotency-Key 不能用于不同请求参数");
            }
            String payloadJson = existing.substring(secondPipe + 1);
            try {
                return objectMapper.readValue(payloadJson, responseType);
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to deserialize cached idempotent response", ex);
            }
        }
        throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "请求幂等状态冲突");
    }

    private void safeDelete(String redisKey) {
        try {
            redisTemplate.delete(redisKey);
        } catch (Exception ignored) {
            // do not mask original failure
        }
    }

    public static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
