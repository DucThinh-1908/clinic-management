package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.AccountDtos.CreateAccountRequest;
import com.clinic.clinic_management.dto.AccountDtos.PurgeSurplusRequest;
import com.clinic.clinic_management.dto.AccountDtos.StatusToggleRequest;
import com.clinic.clinic_management.dto.AuthDtos.UserSummary;
import com.clinic.clinic_management.service.AccountManagementService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/accounts")
public class AccountManagementController {

    @Autowired
    private AccountManagementService accountManagementService;

    @Autowired
    private com.clinic.clinic_management.service.AuthService authService;

    private Long resolveAdminId(Long paramId, String headerId) {
        Long requestedId = paramId;
        if (requestedId == null && headerId != null && !headerId.trim().isEmpty()) {
            try {
                requestedId = Long.parseLong(headerId.trim());
            } catch (NumberFormatException ignored) {}
        }
        return authService.resolveActorId(requestedId);
    }

    @GetMapping
    public ResponseEntity<?> getAllAccounts(
            @RequestParam(required = false) Long requesterId,
            @RequestHeader(value = "X-Requester-Id", required = false) String requesterIdHeader) {
        try {
            Long actorId = resolveAdminId(requesterId, requesterIdHeader);
            return ResponseEntity.ok(accountManagementService.getAllAccounts(actorId));
        } catch (SecurityException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).body(err);
        }
    }

    @PostMapping
    public ResponseEntity<?> createAccount(
            @RequestBody CreateAccountRequest request,
            @RequestParam(required = false) Long adminId,
            @RequestHeader(value = "X-Requester-Id", required = false) String requesterIdHeader,
            HttpServletRequest servletRequest) {
        try {
            Long effectiveAdminId = resolveAdminId(adminId, requesterIdHeader);
            String ipAddress = servletRequest.getRemoteAddr();
            UserSummary created = accountManagementService.createAccount(request, effectiveAdminId, ipAddress);
            return ResponseEntity.ok(created);
        } catch (SecurityException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).body(err);
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> toggleAccountStatus(
            @PathVariable Long id,
            @RequestBody StatusToggleRequest request,
            @RequestParam(required = false) Long adminId,
            @RequestHeader(value = "X-Requester-Id", required = false) String requesterIdHeader,
            HttpServletRequest servletRequest) {
        try {
            Long effectiveAdminId = resolveAdminId(adminId, requesterIdHeader);
            String ipAddress = servletRequest.getRemoteAddr();
            UserSummary updated = accountManagementService.toggleAccountStatus(id, request.getIsActive(), request.getReason(), effectiveAdminId, ipAddress);
            return ResponseEntity.ok(updated);
        } catch (SecurityException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).body(err);
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    @PostMapping("/sync-keycloak")
    public ResponseEntity<?> syncAllFromKeycloak(
            @RequestHeader(value = "X-Requester-Id", required = false) String requesterIdHeader) {
        try {
            return ResponseEntity.ok(accountManagementService.syncUsersFromKeycloak(resolveAdminId(null, requesterIdHeader)));
        } catch (SecurityException e) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/purge-surplus")
    public ResponseEntity<?> purgeSurplusAccounts(
            @RequestBody PurgeSurplusRequest request,
            @RequestHeader(value = "X-Requester-Id", required = false) String requesterIdHeader,
            HttpServletRequest servletRequest) {
        try {
            List<Long> userIds = request.userIds() != null ? request.userIds() : List.of();
            int deleted = accountManagementService.purgeSurplusAccounts(
                    userIds, resolveAdminId(null, requesterIdHeader), servletRequest.getRemoteAddr());
            return ResponseEntity.ok(Map.of("success", true, "message", "Đã xóa " + deleted + " tài khoản thừa.", "deletedCount", deleted));
        } catch (SecurityException e) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).body(Map.of("success", false, "message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
}
