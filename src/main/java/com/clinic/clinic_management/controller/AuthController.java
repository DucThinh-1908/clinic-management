package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.AuthDtos.*;
import com.clinic.clinic_management.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest servletRequest) {
        // Chỉ ghi nhật ký đăng xuất cho tài khoản đã xác thực
        if (authService.isSignedIn()) {
            authService.logout(authService.getVerifiedUser().getId(), servletRequest.getRemoteAddr());
        }
        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("message", "Đăng xuất thành công");
        return ResponseEntity.ok(res);
    }

    @PostMapping("/sync-keycloak")
    public ResponseEntity<?> syncKeycloak(HttpServletRequest request) {
        try {
            return ResponseEntity.ok(authService.loginVerifiedKeycloakUser(getClientIp(request)));
        } catch (org.springframework.security.authentication.LockedException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/display-name")
    public ResponseEntity<?> updateDisplayName(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            Object rawUserId = payload.get("userId");
            Long userId = rawUserId instanceof Number ? ((Number) rawUserId).longValue()
                    : (rawUserId != null ? Long.parseLong(rawUserId.toString()) : null);
            String displayName = (String) payload.get("displayName");
            LoginResponse response = authService.updateDisplayName(authService.resolveActorId(userId), displayName, getClientIp(request));
            if (!response.isSuccess()) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", response.getMessage()));
            }
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

        private String getClientIp(HttpServletRequest request) {
        String xf = request.getHeader("X-Forwarded-For");
        if (xf != null && !xf.isEmpty()) {
            return xf.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

}
