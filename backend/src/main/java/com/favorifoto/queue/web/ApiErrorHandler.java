package com.favorifoto.queue.web;

import com.favorifoto.queue.service.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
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
    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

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

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> integrity(DataIntegrityViolationException e) {
        String msg = e.getMostSpecificCause() != null ? e.getMostSpecificCause().getMessage() : e.getMessage();
        String lower = msg == null ? "" : msg.toLowerCase();
        log.warn("Data integrity violation: {}", msg);
        if (lower.contains("one_active_session_per_room")) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(body("ROOM_BUSY", Map.of("roomName", ""),
                            "Phòng đang có ca chụp khác hoặc đang gọi một lượt khác"));
        }
        if (lower.contains("one_active_session_per_booking")) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(body("BOOKING_ALREADY_ON_AIR", Map.of("roomName", ""),
                            "Lượt đặt này đang chụp hoặc đang được gọi ở một Phòng khác"));
        }
        if (lower.contains("excl_room_reservation_active")) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(body("SLOT_CONFLICT", Map.of(),
                            "Khung giờ này đã có lượt đặt khác. Vui lòng chọn giờ khác"));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(body("CONFLICT", Map.of(), "Dữ liệu bị xung đột. Vui lòng tải lại và thử lại"));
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

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception e) {
        log.error("Unhandled API exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(body("INTERNAL_ERROR", Map.of(), "Hệ thống gặp sự cố tạm thời. Vui lòng thử lại sau"));
    }
}
