package com.favorifoto.queue.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> params;

    public ApiException(HttpStatus status, String message) {
        this(status, defaultCodeFor(status), Map.of(), message);
    }

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, Map.of(), message);
    }

    public ApiException(HttpStatus status, String code, Map<String, Object> params, String message) {
        super(message);
        this.status = status;
        this.code = (code == null || code.isBlank()) ? defaultCodeFor(status) : code;
        this.params = (params == null || params.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public Map<String, Object> getParams() {
        return params;
    }

    private static String defaultCodeFor(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "BAD_REQUEST";
            case UNAUTHORIZED -> "UNAUTHORIZED";
            case FORBIDDEN -> "FORBIDDEN";
            case NOT_FOUND -> "NOT_FOUND";
            case CONFLICT -> "CONFLICT";
            case GONE -> "GONE";
            case TOO_MANY_REQUESTS -> "TOO_MANY_REQUESTS";
            default -> "INTERNAL_ERROR";
        };
    }
}
