package io.github.chipsking.talentforecast.gateway.interfaces.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 生成或接续合法的 X-Request-Id，写入 MDC、响应头并透传至下游路由请求。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Request-Id";
    public static final String MDC_KEY = "requestId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = resolveRequestId(request.getHeader(HEADER_NAME));
        MDC.put(MDC_KEY, requestId);
        request.setAttribute(HEADER_NAME, requestId);
        response.setHeader(HEADER_NAME, requestId);

        HttpServletRequest wrapped = new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                if (HEADER_NAME.equalsIgnoreCase(name)) {
                    return requestId;
                }
                return super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                if (HEADER_NAME.equalsIgnoreCase(name)) {
                    return Collections.enumeration(List.of(requestId));
                }
                return super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                Set<String> names = new LinkedHashSet<>();
                Enumeration<String> original = super.getHeaderNames();
                while (original.hasMoreElements()) {
                    String n = original.nextElement();
                    if (!HEADER_NAME.equalsIgnoreCase(n)) {
                        names.add(n);
                    }
                }
                names.add(HEADER_NAME);
                return Collections.enumeration(names);
            }
        };

        try {
            filterChain.doFilter(wrapped, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static String resolveRequestId(String incoming) {
        if (incoming == null) {
            return UUID.randomUUID().toString();
        }
        String trimmed = incoming.trim();
        if (trimmed.isEmpty() || trimmed.length() > 128 || trimmed.indexOf('\r') >= 0 || trimmed.indexOf('\n') >= 0) {
            return UUID.randomUUID().toString();
        }
        return trimmed;
    }
}
