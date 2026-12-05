package io.github.chipsking.talentforecast.curriculum.domain;

import org.springframework.http.HttpStatus;

import java.util.Map;

public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final Map<String, Object> details;

    public ApiException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, Map.of(), null);
    }

    public ApiException(HttpStatus status, String errorCode, String message, Map<String, Object> details) {
        this(status, errorCode, message, details, null);
    }

    public ApiException(HttpStatus status, String errorCode, String message, Throwable cause) {
        this(status, errorCode, message, Map.of(), cause);
    }

    public ApiException(HttpStatus status, String errorCode, String message, Map<String, Object> details, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errorCode = errorCode;
        this.details = details == null ? Map.of() : details;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
