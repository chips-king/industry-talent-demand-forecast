package io.github.chipsking.talentforecast.user.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.interfaces.web.ErrorView;
import io.github.chipsking.talentforecast.user.interfaces.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 内部服务调用令牌校验过滤器（/internal/v1/**）。
 */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final byte[] expectedTokenBytes;
    private final ObjectMapper objectMapper;

    public InternalTokenFilter(@Value("${app.security.internal-token}") String expectedToken,
                               ObjectMapper objectMapper) {
        if (expectedToken == null || expectedToken.isBlank()) {
            throw new IllegalArgumentException("app.security.internal-token must not be blank");
        }
        this.expectedTokenBytes = expectedToken.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String incoming = request.getHeader(INTERNAL_TOKEN_HEADER);
        if (incoming == null || incoming.isBlank()) {
            writeError(request, response, HttpStatus.UNAUTHORIZED, "MISSING_INTERNAL_TOKEN", "缺少内部调用凭证");
            return;
        }
        if (!MessageDigest.isEqual(expectedTokenBytes, incoming.getBytes(StandardCharsets.UTF_8))) {
            writeError(request, response, HttpStatus.FORBIDDEN, "INVALID_INTERNAL_TOKEN", "内部调用凭证无效");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Object attr = request.getAttribute(RequestIdFilter.HEADER_NAME);
        String requestId = attr != null ? attr.toString() : (MDC.get(RequestIdFilter.MDC_KEY) == null ? "" : MDC.get(RequestIdFilter.MDC_KEY));
        response.getWriter().write(objectMapper.writeValueAsString(ErrorView.of(code, message, requestId)));
    }
}
