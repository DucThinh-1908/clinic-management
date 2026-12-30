package com.clinic.clinic_management.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Lỗi phân quyền ở các controller không tự bắt lỗi: trả 403 kèm thông báo thay vì 500 */
@RestControllerAdvice
public class ApiSecurityExceptionHandler {

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, Object>> handleSecurityException(SecurityException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
    }
}
