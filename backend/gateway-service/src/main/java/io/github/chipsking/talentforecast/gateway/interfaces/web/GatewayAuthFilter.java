package io.github.chipsking.talentforecast.gateway.interfaces.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.gateway.domain.GatewayJwtCodec;
import io.github.chipsking.talentforecast.gateway.domain.GatewaySignatureGenerator;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 网关认证与内部身份头签发过滤器：清洗客户端伪造身份头，校验 JWT 与 Redis 会话，注入签名上下文头。
 */
// Implements: REQ-11, AC-11, D-04
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class GatewayAuthFilter extends OncePerRequestFilter {

    private static final String SESSION_KEY_PREFIX = "auth:session:";

    private final GatewayJwtCodec jwtCodec;
    private final GatewaySignatureGenerator signatureGenerator;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public GatewayAuthFilter(GatewayJwtCodec jwtCodec,
                             GatewaySignatureGenerator signatureGenerator,
                             StringRedisTemplate redisTemplate,
                             ObjectMapper objectMapper) {
        this.jwtCodec = jwtCodec;
        this.signatureGenerator = signatureGenerator;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path.startsWith("/actuator/") || !path.startsWith("/api/v1/")) {
            filterChain.doFilter(request, response);
            return;
        }

        if ("POST".equalsIgnoreCase(request.getMethod()) && "/api/v1/auth/login".equals(path)) {
            filterChain.doFilter(wrapWithSanitizedHeaders(request, Map.of()), response);
            return;
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "缺少有效认证令牌");
            return;
        }
        String token = authHeader.substring(7).trim();
        GatewayJwtCodec.VerifiedClaims claims = jwtCodec.verify(token);
        if (claims == null) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "认证令牌无效或已过期");
            return;
        }

        String rawSession;
        try {
            rawSession = redisTemplate.opsForValue().get(SESSION_KEY_PREFIX + claims.sessionId());
        } catch (DataAccessException ex) {
            writeError(request, response, HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用");
            return;
        }
        if (rawSession == null || rawSession.isBlank()) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
            return;
        }

        JsonNode sessionNode;
        try {
            sessionNode = objectMapper.readTree(rawSession);
        } catch (Exception ex) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "会话状态无效");
            return;
        }

        long sessionUserId = sessionNode.path("userId").asLong(-1L);
        long sessionVer = sessionNode.path("credentialVersion").asLong(-1L);
        if (sessionUserId != claims.userId() || sessionVer != claims.credentialVersion()) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话凭据已变更，请重新登录");
            return;
        }

        String userId = String.valueOf(sessionUserId);
        String sessionId = claims.sessionId();
        String roles = joinStringArray(sessionNode.path("roleCodes"));
        String permissions = joinStringArray(sessionNode.path("permissionCodes"));
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String requestId = resolveRequestId(request);
        String signature = signatureGenerator.sign(userId, sessionId, roles, permissions, timestamp, requestId);

        Map<String, String> injected = new LinkedHashMap<>();
        injected.put("X-User-Id", userId);
        injected.put("X-Session-Id", sessionId);
        injected.put("X-User-Roles", roles);
        injected.put("X-User-Permissions", permissions);
        injected.put("X-Gateway-Timestamp", timestamp);
        injected.put("X-Gateway-Signature", signature);

        filterChain.doFilter(wrapWithSanitizedHeaders(request, injected), response);
    }

    private static HttpServletRequest wrapWithSanitizedHeaders(HttpServletRequest request, Map<String, String> injected) {
        Map<String, String> normalizedInjected = new LinkedHashMap<>();
        injected.forEach((k, v) -> normalizedInjected.put(k.toLowerCase(Locale.ROOT), v));

        return new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                if (name == null) {
                    return null;
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (normalizedInjected.containsKey(lower)) {
                    return normalizedInjected.get(lower);
                }
                if (isForbiddenClientHeader(lower)) {
                    return null;
                }
                return super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                if (name == null) {
                    return Collections.emptyEnumeration();
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (normalizedInjected.containsKey(lower)) {
                    return Collections.enumeration(List.of(normalizedInjected.get(lower)));
                }
                if (isForbiddenClientHeader(lower)) {
                    return Collections.emptyEnumeration();
                }
                return super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                Set<String> names = new LinkedHashSet<>();
                Enumeration<String> original = super.getHeaderNames();
                while (original.hasMoreElements()) {
                    String n = original.nextElement();
                    if (!isForbiddenClientHeader(n.toLowerCase(Locale.ROOT))) {
                        names.add(n);
                    }
                }
                names.addAll(injected.keySet());
                return Collections.enumeration(names);
            }
        };
    }

    private static boolean isForbiddenClientHeader(String lowerName) {
        return lowerName.startsWith("x-user-")
                || lowerName.startsWith("x-gateway-")
                || "x-session-id".equals(lowerName)
                || "x-internal-token".equals(lowerName);
    }

    private static String joinStringArray(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return "";
        }
        List<String> items = new ArrayList<>();
        arrayNode.forEach(item -> items.add(item.asText()));
        return String.join(",", items);
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, String errorCode, String message) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(
                ErrorView.of(errorCode, message, resolveRequestId(request))));
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestIdFilter.HEADER_NAME);
        if (attr != null) {
            return attr.toString();
        }
        String mdc = MDC.get(RequestIdFilter.MDC_KEY);
        return mdc != null ? mdc : "";
    }
}
