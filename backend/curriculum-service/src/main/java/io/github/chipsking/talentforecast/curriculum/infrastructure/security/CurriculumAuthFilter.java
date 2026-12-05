package io.github.chipsking.talentforecast.curriculum.infrastructure.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumGatewaySignatureCodec;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumJwtCodec;
import io.github.chipsking.talentforecast.curriculum.interfaces.web.ErrorView;
import io.github.chipsking.talentforecast.curriculum.interfaces.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Component
public class CurriculumAuthFilter extends OncePerRequestFilter {

    private static final String SESSION_KEY_PREFIX = "auth:session:";

    private final CurriculumJwtCodec jwtCodec;
    private final CurriculumGatewaySignatureCodec gatewaySignatureCodec;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public CurriculumAuthFilter(CurriculumJwtCodec jwtCodec,
                                CurriculumGatewaySignatureCodec gatewaySignatureCodec,
                                StringRedisTemplate redisTemplate,
                                ObjectMapper objectMapper) {
        this.jwtCodec = jwtCodec;
        this.gatewaySignatureCodec = gatewaySignatureCodec;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String forwardedUserId = request.getHeader("X-User-Id");
            if (forwardedUserId != null) {
                String sessionId = request.getHeader("X-Session-Id");
                String roles = request.getHeader("X-User-Roles");
                String perms = request.getHeader("X-User-Permissions");
                String ts = request.getHeader("X-Gateway-Timestamp");
                String sig = request.getHeader("X-Gateway-Signature");
                String requestId = resolveRequestId(request);
                if (!gatewaySignatureCodec.verify(forwardedUserId, sessionId, roles, perms, ts, requestId, sig)) {
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GATEWAY_SIGNATURE", "网关内部身份签名无效");
                }
                long parsedUserId;
                try {
                    parsedUserId = Long.parseLong(forwardedUserId);
                } catch (NumberFormatException ex) {
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GATEWAY_SIGNATURE", "网关用户标识无效");
                }
                CurriculumAuthPrincipal principal = loadSessionPrincipal(sessionId, parsedUserId, null);
                setSecurityContext(principal);
                filterChain.doFilter(request, response);
                return;
            }

            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7).trim();
                CurriculumJwtCodec.VerifiedClaims claims = jwtCodec.verify(token);
                CurriculumAuthPrincipal principal = loadSessionPrincipal(
                        claims.sessionId(), claims.userId(), claims.credentialVersion());
                setSecurityContext(principal);
            }
            filterChain.doFilter(request, response);
        } catch (ApiException ex) {
            SecurityContextHolder.clearContext();
            writeError(request, response, ex.getStatus(), ex.getErrorCode(), ex.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private CurriculumAuthPrincipal loadSessionPrincipal(String sessionId, long expectedUserId, Long expectedVersion) {
        String raw;
        try {
            raw = redisTemplate.opsForValue().get(SESSION_KEY_PREFIX + sessionId);
        } catch (DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STORE_UNAVAILABLE", "认证会话存储不可用", ex);
        }
        if (raw == null || raw.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            long uid = node.path("userId").asLong(-1L);
            long ver = node.path("credentialVersion").asLong(-1L);
            if (uid != expectedUserId || (expectedVersion != null && ver != expectedVersion)) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
            }
            List<String> roleCodes = readStringList(node.path("roleCodes"));
            List<String> permCodes = readStringList(node.path("permissionCodes"));
            return new CurriculumAuthPrincipal(
                    uid,
                    sessionId,
                    node.path("accountKey").asText(""),
                    node.path("displayName").asText(""),
                    ver,
                    roleCodes,
                    permCodes
            );
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "会话状态无效");
        }
    }

    private static List<String> readStringList(JsonNode arrayNode) {
        List<String> result = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            arrayNode.forEach(item -> result.add(item.asText()));
        }
        return result;
    }

    private static void setSecurityContext(CurriculumAuthPrincipal principal) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        principal.roleCodes().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        principal.permissionCodes().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(
                ErrorView.of(code, message, resolveRequestId(request))));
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
