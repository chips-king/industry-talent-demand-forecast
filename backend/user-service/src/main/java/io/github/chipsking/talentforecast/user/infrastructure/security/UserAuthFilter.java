package io.github.chipsking.talentforecast.user.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.domain.AuthSession;
import io.github.chipsking.talentforecast.user.domain.GatewaySignatureCodec;
import io.github.chipsking.talentforecast.user.domain.JwtTokenCodec;
import io.github.chipsking.talentforecast.user.infrastructure.redis.RedisSessionRepository;
import io.github.chipsking.talentforecast.user.interfaces.web.ErrorView;
import io.github.chipsking.talentforecast.user.interfaces.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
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

/**
 * 鉴权上下文解析过滤器：校验网关 HMAC 签名头或 Bearer JWT + Redis 活跃会话。
 */
@Component
public class UserAuthFilter extends OncePerRequestFilter {

    private final JwtTokenCodec jwtTokenCodec;
    private final GatewaySignatureCodec gatewaySignatureCodec;
    private final RedisSessionRepository sessionRepository;
    private final ObjectMapper objectMapper;

    public UserAuthFilter(JwtTokenCodec jwtTokenCodec,
                          GatewaySignatureCodec gatewaySignatureCodec,
                          RedisSessionRepository sessionRepository,
                          ObjectMapper objectMapper) {
        this.jwtTokenCodec = jwtTokenCodec;
        this.gatewaySignatureCodec = gatewaySignatureCodec;
        this.sessionRepository = sessionRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/actuator/") || path.startsWith("/internal/v1/")) {
            return true;
        }
        return "POST".equalsIgnoreCase(request.getMethod()) && "/api/v1/auth/login".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String forwardedUserId = request.getHeader("X-User-Id");
            if (forwardedUserId != null) {
                AuthPrincipal principal = authenticateFromGatewayHeaders(request, forwardedUserId);
                setSecurityContext(principal);
                filterChain.doFilter(request, response);
                return;
            }

            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7).trim();
                JwtTokenCodec.VerifiedClaims claims = jwtTokenCodec.verify(token);
                AuthSession session = sessionRepository.findBySessionId(claims.sessionId());
                if (session == null
                        || session.userId() != claims.userId()
                        || session.credentialVersion() != claims.credentialVersion()) {
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
                }
                setSecurityContext(toPrincipal(session));
            }
            filterChain.doFilter(request, response);
        } catch (ApiException ex) {
            SecurityContextHolder.clearContext();
            writeErrorResponse(request, response, ex.getStatus(), ex.getErrorCode(), ex.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private AuthPrincipal authenticateFromGatewayHeaders(HttpServletRequest request, String forwardedUserId) {
        String sessionId = request.getHeader("X-Session-Id");
        String roles = request.getHeader("X-User-Roles");
        String permissions = request.getHeader("X-User-Permissions");
        String timestamp = request.getHeader("X-Gateway-Timestamp");
        String signature = request.getHeader("X-Gateway-Signature");
        String requestId = resolveRequestId(request);

        boolean validSig = gatewaySignatureCodec.verify(
                forwardedUserId, sessionId, roles, permissions, timestamp, requestId, signature);
        if (!validSig) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GATEWAY_SIGNATURE", "网关内部身份签名无效");
        }
        AuthSession session = sessionRepository.findBySessionId(sessionId);
        long parsedUserId;
        try {
            parsedUserId = Long.parseLong(forwardedUserId);
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GATEWAY_SIGNATURE", "网关用户标识无效");
        }
        if (session == null || session.userId() != parsedUserId) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
        }
        return toPrincipal(session);
    }

    private static AuthPrincipal toPrincipal(AuthSession session) {
        return new AuthPrincipal(
                session.userId(),
                session.sessionId(),
                session.accountKey(),
                session.displayName(),
                session.credentialVersion(),
                session.roleCodes(),
                session.permissionCodes(),
                session.dataScopes()
        );
    }

    private static void setSecurityContext(AuthPrincipal principal) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (principal.roleCodes() != null) {
            for (String role : principal.roleCodes()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }
        }
        if (principal.permissionCodes() != null) {
            for (String perm : principal.permissionCodes()) {
                authorities.add(new SimpleGrantedAuthority(perm));
            }
        }
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(principal, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private void writeErrorResponse(HttpServletRequest request, HttpServletResponse response,
                                    HttpStatus status, String errorCode, String message) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorView view = ErrorView.of(errorCode, message, resolveRequestId(request));
        response.getWriter().write(objectMapper.writeValueAsString(view));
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
