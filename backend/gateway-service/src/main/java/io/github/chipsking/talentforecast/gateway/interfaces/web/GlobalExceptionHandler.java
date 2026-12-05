package io.github.chipsking.talentforecast.gateway.interfaces.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorView> handleNotFound(NoResourceFoundException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorView.of("RESOURCE_NOT_FOUND", "请求的资源或路由不存在", requestId));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorView> handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.error("Unhandled gateway exception requestId={}", requestId, ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorView.of("INTERNAL_ERROR", "网关处理失败，请稍后重试", requestId));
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
