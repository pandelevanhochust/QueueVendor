package com.favorifoto.queue.web;

import com.favorifoto.queue.service.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Structured error responses ({code, params, message}) so clients can localize every API error cleanly. */
@RestControllerAdvice
public class ApiErrorHandler {
    private static Map<String, Object> body(String code, Map<String, Object> params, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", code);
        out.put("params", params == null ? Map.of() : params);
        out.put("message", message == null ? "" : message);
        return out;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> api(ApiException e) {
        return ResponseEntity.status(e.getStatus())
                .body(body(e.getCode(), e.getParams(), e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(body("INVALID_REQUEST_BODY", Map.of(), "Dữ liệu không hợp lệ"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> uploadTooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(body("IMAGE_TOO_LARGE", Map.of("maxMb", 5), "Ảnh vượt quá 5 MB"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> typeMismatch(MethodArgumentTypeMismatchException e) {
        Map<String, Object> params = e.getName() != null ? Map.of("field", e.getName()) : Map.of();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(body("INVALID_PARAMETER", params, "Tham số không hợp lệ"));
    }
}
