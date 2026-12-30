package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.ContactRequestDtos.HandleRequest;
import com.clinic.clinic_management.dto.ContactRequestDtos.SubmitRequest;
import com.clinic.clinic_management.service.AuthService;
import com.clinic.clinic_management.service.ContactRequestService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Form liên hệ và đặt lịch nhanh trên website: khách gửi công khai, lễ tân và quản lý xem, xử lý.
 * Quyền truy cập phần nhân viên được chặn ở SecurityConfig.
 */
@RestController
public class ContactRequestController {

    private final ContactRequestService service;
    private final AuthService authService;

    public ContactRequestController(ContactRequestService service, AuthService authService) {
        this.service = service;
        this.authService = authService;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleTooMany(IllegalStateException e) {
        return ResponseEntity.status(429).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
    }

    @PostMapping("/api/public/contact-requests")
    public ResponseEntity<?> submit(@RequestBody SubmitRequest req, HttpServletRequest http) {
        Long userId = authService.isSignedIn() ? authService.resolveActorId(null) : null;
        String forwarded = http.getHeader("X-Forwarded-For");
        String sender = (forwarded != null && !forwarded.isBlank()) ? forwarded.split(",")[0].trim() : http.getRemoteAddr();
        var saved = service.submit(req, userId, sender);
        return ResponseEntity.ok(Map.of("success", true, "id", saved.id,
                "message", "Phòng khám đã ghi nhận yêu cầu và sẽ liên hệ lại với bạn."));
    }

    @GetMapping("/api/contact-requests")
    public ResponseEntity<?> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(service.list(status));
    }

    @GetMapping("/api/contact-requests/new-count")
    public ResponseEntity<?> newCount() {
        return ResponseEntity.ok(Map.of("count", service.countNew()));
    }

    @PutMapping("/api/contact-requests/{id}")
    public ResponseEntity<?> handle(@PathVariable Long id, @RequestBody HandleRequest req) {
        return ResponseEntity.ok(service.handle(id, req, authService.resolveActorId(null)));
    }
}
