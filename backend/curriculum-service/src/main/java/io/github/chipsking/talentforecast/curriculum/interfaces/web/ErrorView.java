package io.github.chipsking.talentforecast.curriculum.interfaces.web;

import java.util.Map;

/**
 * 统一结构化错误响应体。
 */
public record ErrorView(
        String errorCode,
        String message,
        String requestId,
        Map<String, Object> details
) {
    public static ErrorView of(String errorCode, String message, String requestId) {
        return new ErrorView(errorCode, message, requestId, Map.of());
    }
}
