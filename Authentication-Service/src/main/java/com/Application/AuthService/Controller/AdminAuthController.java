package com.Application.AuthService.Controller;

import com.Application.AuthService.Dto.AdminUserRoleRequest;
import com.Application.AuthService.Dto.AdminUserStatusRequest;
import com.Application.AuthService.Entity.AuthAdminAuditLog;
import com.Application.AuthService.Service.AdminAuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/auth/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminAuthController {

    private final AdminAuthService adminAuthService;

    @GetMapping("/overview")
    public ResponseEntity<Map<String, Object>> getOverview(
            @RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(adminAuthService.getOverview(days));
    }

    @GetMapping("/users")
    public ResponseEntity<Page<Map<String, Object>>> listUsers(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String planCode,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminAuthService.listUsers(
                query, role, status, planCode, from, to, sortBy, sortDir, page, size));
    }

    @GetMapping("/users/{userId}")
    public ResponseEntity<Map<String, Object>> getUserDetail(@PathVariable String userId) {
        return ResponseEntity.ok(adminAuthService.getUserDetail(userId));
    }

    @PatchMapping("/users/{userId}/status")
    public ResponseEntity<Map<String, Object>> updateUserStatus(
            Authentication authentication,
            @PathVariable String userId,
            @Valid @RequestBody AdminUserStatusRequest request) {
        return ResponseEntity.ok(adminAuthService.updateUserStatus(authentication, userId, request));
    }

    @PatchMapping("/users/{userId}/roles")
    public ResponseEntity<Map<String, Object>> updateUserRole(
            Authentication authentication,
            @PathVariable String userId,
            @Valid @RequestBody AdminUserRoleRequest request) {
        return ResponseEntity.ok(adminAuthService.updateUserRole(authentication, userId, request));
    }

    @DeleteMapping("/users/{userId}")
    public ResponseEntity<Map<String, Object>> deleteUser(
            Authentication authentication,
            @PathVariable String userId,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(adminAuthService.softDeleteUser(authentication, userId, reason));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<Page<AuthAdminAuditLog>> listAuditLogs(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetUserId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(adminAuthService.listAuditLogs(query, action, targetUserId, page, size));
    }
}
