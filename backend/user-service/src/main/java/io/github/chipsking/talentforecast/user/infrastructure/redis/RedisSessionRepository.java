package io.github.chipsking.talentforecast.user.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthSession;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 基于 Redis 的用户会话与即时吊销存储。
 */
@Repository
public class RedisSessionRepository {

    private static final String SESSION_KEY_PREFIX = "auth:session:";
    private static final String USER_SESSIONS_PREFIX = "auth:user-sessions:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisSessionRepository(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public void save(AuthSession session, long ttlSeconds) {
        try {
            String json = objectMapper.writeValueAsString(session);
            Duration ttl = Duration.ofSeconds(Math.max(1L, ttlSeconds));
            redisTemplate.opsForValue().set(SESSION_KEY_PREFIX + session.sessionId(), json, ttl);
            String userSetKey = USER_SESSIONS_PREFIX + session.userId();
            redisTemplate.opsForSet().add(userSetKey, session.sessionId());
            redisTemplate.expire(userSetKey, ttl);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize auth session", ex);
        }
    }

    public AuthSession findBySessionId(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return null;
        }
        try {
            String raw = redisTemplate.opsForValue().get(SESSION_KEY_PREFIX + sessionId);
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return objectMapper.readValue(raw, AuthSession.class);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用", ex);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "认证会话数据损坏");
        }
    }

    public void deleteSession(String sessionId, long userId) {
        try {
            redisTemplate.delete(SESSION_KEY_PREFIX + sessionId);
            redisTemplate.opsForSet().remove(USER_SESSIONS_PREFIX + userId, sessionId);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用", ex);
        }
    }

    public void revokeAllUserSessions(long userId) {
        String userSetKey = USER_SESSIONS_PREFIX + userId;
        try {
            Set<String> sids = redisTemplate.opsForSet().members(userSetKey);
            List<String> keysToDelete = new ArrayList<>();
            if (sids != null) {
                for (String sid : sids) {
                    keysToDelete.add(SESSION_KEY_PREFIX + sid);
                }
            }
            keysToDelete.add(userSetKey);
            redisTemplate.delete(keysToDelete);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用", ex);
        }
    }
}
