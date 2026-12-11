package com.Application.AuthService.Service;

import com.Application.AuthService.Dto.AdminUserRoleRequest;
import com.Application.AuthService.Dto.AdminUserStatusRequest;
import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.AuthAdminAuditLog;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.repository.AuthAdminAuditLogRepository;
import com.Application.AuthService.repository.RefreshTokenRepository;
import com.Application.AuthService.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AdminAuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthAdminAuditLogRepository auditLogRepository;
    private final UserAccessControlService accessControlService;

    @Transactional(readOnly = true)
    public Map<String, Object> getOverview(int trendDays) {
        int clampedDays = Math.max(7, Math.min(90, trendDays));
        Instant now = Instant.now();
        Instant todayStart = now.truncatedTo(ChronoUnit.DAYS);
        Instant weekStart = now.minus(7, ChronoUnit.DAYS);
        Instant monthStart = now.minus(30, ChronoUnit.DAYS);
        Instant trendStart = now.minus(clampedDays - 1L, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS);

        Map<String, Long> planCounts = new LinkedHashMap<>();
        for (Object[] row : userRepository.countUsersByPlanCode()) {
            planCounts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }

        Map<LocalDate, Long> dailyBuckets = new LinkedHashMap<>();
        LocalDate startDay = trendStart.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endDay = now.atZone(ZoneOffset.UTC).toLocalDate();
        for (LocalDate d = startDay; !d.isAfter(endDay); d = d.plusDays(1)) {
            dailyBuckets.put(d, 0L);
        }
        for (UserEntity u : userRepository.findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(Timestamp.from(trendStart))) {
            if (u.getCreatedAt() != null) {
                LocalDate d = u.getCreatedAt().toInstant().atZone(ZoneOffset.UTC).toLocalDate();
                dailyBuckets.computeIfPresent(d, (k, v) -> v + 1);
            }
        }
        List<Map<String, Object>> registrationTrend = dailyBuckets.entrySet().stream()
                .map(e -> {
                    Map<String, Object> pt = new LinkedHashMap<>();
                    pt.put("date", e.getKey().toString());
                    pt.put("count", e.getValue());
                    return pt;
                })
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalUsers", userRepository.count());
        result.put("activeUsers", userRepository.countByEffectiveStatus(AccountStatus.ACTIVE));
        result.put("blockedUsers", userRepository.countByEffectiveStatus(AccountStatus.BLOCKED));
        result.put("suspendedUsers", userRepository.countByEffectiveStatus(AccountStatus.SUSPENDED));
        result.put("deletedUsers", userRepository.countByEffectiveStatus(AccountStatus.DELETED));
        result.put("verifiedUsers", userRepository.countVerifiedUsers());
        result.put("newUsersToday", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(todayStart)));
        result.put("newUsersThisWeek", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(weekStart)));
        result.put("newUsersThisMonth", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(monthStart)));
        result.put("adminCount", userRepository.countByRole(Role.ROLE_ADMIN));
        result.put("userCount", userRepository.countByRole(Role.ROLE_USER));
        result.put("freeUsers", planCounts.getOrDefault("FREE", 0L));
        result.put("proUsers", planCounts.getOrDefault("PRO", 0L));
        result.put("proPlusUsers", planCounts.getOrDefault("PRO_PLUS", 0L));
        result.put("planDistribution", planCounts);
        result.put("registrationTrend", registrationTrend);
        result.put("registrationEnabled", accessControlService.isRegistrationEnabled());
        return result;
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> listUsers(
            String query,
            String roleFilter,
            String statusFilter,
            String planCode,
            Instant from,
            Instant to,
            String sortBy,
            String sortDir,
            int page,
            int size) {
        Role role = parseRoleNullable(roleFilter);
        AccountStatus status = parseStatusNullable(statusFilter);
        Sort sort = buildSort(sortBy, sortDir);
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), sort);

        Timestamp fromTs = from != null ? Timestamp.from(from) : null;
        Timestamp toTs = to != null ? Timestamp.from(to) : null;

        return userRepository.searchAdminUsers(
                        query != null ? query.trim() : "",
                        role,
                        status,
                        planCode != null ? planCode.trim() : "",
                        fromTs,
                        toTs,
                        pageable)
                .map(this::toAdminUserDto);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getUserDetail(String userId) {
        UserEntity user = findByUserIdOrThrow(userId);
        Map<String, Object> detail = new LinkedHashMap<>(toAdminUserDto(user));
        Page<AuthAdminAuditLog> logs = auditLogRepository.searchLogs(null, null, user.getUserId(), PageRequest.of(0, 20));
        detail.put("auditLogs", logs.getContent());
        return detail;
    }

    @Transactional
    public Map<String, Object> updateUserStatus(Authentication authentication, String targetUserId, AdminUserStatusRequest request) {
        UserEntity admin = requireActiveAdmin(authentication);
        UserEntity target = findByUserIdOrThrow(targetUserId);

        String action = request.action().trim().toUpperCase();
        String reason = request.reason().trim();
        Timestamp now = Timestamp.from(Instant.now());

        switch (action) {
            case "BLOCK" -> {
                guardNotSelfAndNotLastAdmin(admin, target, "BLOCK_USER", reason);
                target.setStatus(AccountStatus.BLOCKED);
                target.setStatusReason(reason);
                target.setStatusUpdatedAt(now);
                userRepository.save(target);
                refreshTokenRepository.revokeAllByUserId(target.getId());
                accessControlService.markUserRestricted(target.getUserId(), AccountStatus.BLOCKED);
            }
            case "SUSPEND" -> {
                guardNotSelfAndNotLastAdmin(admin, target, "SUSPEND_USER", reason);
                target.setStatus(AccountStatus.SUSPENDED);
                target.setStatusReason(reason);
                target.setStatusUpdatedAt(now);
                userRepository.save(target);
                refreshTokenRepository.revokeAllByUserId(target.getId());
                accessControlService.markUserRestricted(target.getUserId(), AccountStatus.SUSPENDED);
            }
            case "UNBLOCK", "REACTIVATE", "RESTORE" -> {
                target.setStatus(AccountStatus.ACTIVE);
                target.setStatusReason(reason);
                target.setStatusUpdatedAt(now);
                if ("RESTORE".equals(action)) {
                    target.setDeletedAt(null);
                }
                userRepository.save(target);
                accessControlService.clearUserRestriction(target.getUserId());
            }
            case "REVOKE_SESSIONS" -> {
                refreshTokenRepository.revokeAllByUserId(target.getId());
                accessControlService.revokeActiveSessions(target.getUserId());
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported status action: " + action);
        }

        recordAudit(admin, target, "USER_" + action, reason, "SUCCESS",
                String.format("{\"newStatus\":\"%s\"}", target.effectiveStatus().name()));

        return toAdminUserDto(target);
    }

    @Transactional
    public Map<String, Object> updateUserRole(Authentication authentication, String targetUserId, AdminUserRoleRequest request) {
        UserEntity admin = requireActiveAdmin(authentication);
        UserEntity target = findByUserIdOrThrow(targetUserId);

        Role newRole = parseRoleRequired(request.role());
        String reason = request.reason().trim();
        Role previousRole = target.getRole() != null ? target.getRole() : Role.ROLE_USER;

        if (previousRole == newRole) {
            return toAdminUserDto(target);
        }

        if (previousRole == Role.ROLE_ADMIN && newRole != Role.ROLE_ADMIN) {
            guardNotSelfAndNotLastAdmin(admin, target, "REVOKE_ADMIN_ROLE", reason);
        }

        target.setRole(newRole);
        userRepository.save(target);

        // Force token refresh / re-login when privilege level changes
        refreshTokenRepository.revokeAllByUserId(target.getId());
        accessControlService.revokeActiveSessions(target.getUserId());

        String actionName = newRole == Role.ROLE_ADMIN ? "GRANT_ROLE_ADMIN" : "REVOKE_ROLE_ADMIN";
        recordAudit(admin, target, actionName, reason, "SUCCESS",
                String.format("{\"previousRole\":\"%s\",\"newRole\":\"%s\"}", previousRole.name(), newRole.name()));

        return toAdminUserDto(target);
    }

    @Transactional
    public Map<String, Object> softDeleteUser(Authentication authentication, String targetUserId, String reason) {
        UserEntity admin = requireActiveAdmin(authentication);
        UserEntity target = findByUserIdOrThrow(targetUserId);

        String effectiveReason = (reason == null || reason.isBlank()) ? "Soft-deleted by administrator" : reason.trim();
        guardNotSelfAndNotLastAdmin(admin, target, "DELETE_USER", effectiveReason);

        Timestamp now = Timestamp.from(Instant.now());
        target.setStatus(AccountStatus.DELETED);
        target.setDeletedAt(now);
        target.setStatusReason(effectiveReason);
        target.setStatusUpdatedAt(now);
        userRepository.save(target);

        refreshTokenRepository.revokeAllByUserId(target.getId());
        accessControlService.markUserRestricted(target.getUserId(), AccountStatus.DELETED);

        recordAudit(admin, target, "DELETE_USER", effectiveReason, "SUCCESS", "{\"deletionMode\":\"SOFT_DELETE\"}");
        return toAdminUserDto(target);
    }

    @Transactional(readOnly = true)
    public Page<AuthAdminAuditLog> listAuditLogs(String query, String action, String targetUserId, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        return auditLogRepository.searchLogs(
                query != null ? query.trim() : "",
                action != null ? action.trim() : "",
                targetUserId != null ? targetUserId.trim() : "",
                pageable);
    }

    private UserEntity requireActiveAdmin(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        UserEntity admin = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Admin account not found"));
        if (admin.getRole() != Role.ROLE_ADMIN || admin.effectiveStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active ROLE_ADMIN privileges required");
        }
        return admin;
    }

    private UserEntity findByUserIdOrThrow(String userId) {
        return userRepository.findByUserId(userId != null ? userId.trim() : "")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private void guardNotSelfAndNotLastAdmin(UserEntity admin, UserEntity target, String attemptedAction, String reason) {
        if (admin.getUserId().equals(target.getUserId())) {
            recordAudit(admin, target, attemptedAction, reason, "REJECTED", "{\"error\":\"SELF_ACTION_FORBIDDEN\"}");
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Administrators cannot block, suspend, delete, or demote their own account.");
        }
        if (target.getRole() == Role.ROLE_ADMIN && target.effectiveStatus() == AccountStatus.ACTIVE) {
            long activeAdmins = userRepository.countByRoleAndEffectiveStatus(Role.ROLE_ADMIN, AccountStatus.ACTIVE);
            if (activeAdmins <= 1) {
                recordAudit(admin, target, attemptedAction, reason, "REJECTED", "{\"error\":\"LAST_ADMIN_PROTECTED\"}");
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cannot deactivate or demote the last active administrator account.");
            }
        }
    }

    private void recordAudit(UserEntity admin, UserEntity target, String action, String reason, String result, String metadata) {
        auditLogRepository.save(AuthAdminAuditLog.builder()
                .adminUserId(admin.getUserId())
                .adminEmail(admin.getEmail())
                .targetUserId(target != null ? target.getUserId() : null)
                .targetEmail(target != null ? target.getEmail() : null)
                .action(action)
                .reason(reason)
                .result(result)
                .metadata(metadata)
                .build());
    }

    private Map<String, Object> toAdminUserDto(UserEntity u) {
        Role roleEnum = u.getRole() != null ? u.getRole() : Role.ROLE_USER;
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("userId", u.getUserId());
        dto.put("username", u.getUsername());
        dto.put("email", u.getEmail());
        dto.put("role", roleEnum.name().replace("ROLE_", ""));
        dto.put("roles", List.of(roleEnum.name()));
        dto.put("status", u.effectiveStatus().name());
        dto.put("statusReason", u.getStatusReason());
        dto.put("statusUpdatedAt", u.getStatusUpdatedAt());
        dto.put("isAccountVerified", Boolean.TRUE.equals(u.getIsAccountVerified()));
        dto.put("provider", u.getProvider() != null ? u.getProvider().name() : "LOCAL");
        dto.put("planCode", u.getPlanCode() != null ? u.getPlanCode() : "FREE");
        dto.put("entitlementExpiresAt", u.getEntitlementExpiresAt());
        dto.put("lastLoginAt", u.getLastLoginAt());
        dto.put("deletedAt", u.getDeletedAt());
        dto.put("createdAt", u.getCreatedAt());
        dto.put("updatedAt", u.getUpdatedAt());
        return dto;
    }

    private Role parseRoleNullable(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return parseRoleRequired(raw);
    }

    private Role parseRoleRequired(String raw) {
        String normalized = raw.trim().toUpperCase();
        if (!normalized.startsWith("ROLE_")) {
            normalized = "ROLE_" + normalized;
        }
        try {
            return Role.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role: " + raw);
        }
    }

    private AccountStatus parseStatusNullable(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return AccountStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account status: " + raw);
        }
    }

    private Sort buildSort(String sortBy, String sortDir) {
        String property = switch (sortBy == null ? "" : sortBy.trim()) {
            case "email" -> "email";
            case "username" -> "username";
            case "lastLoginAt" -> "lastLoginAt";
            case "planCode" -> "planCode";
            case "status" -> "status";
            default -> "createdAt";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(direction, property);
    }
}
