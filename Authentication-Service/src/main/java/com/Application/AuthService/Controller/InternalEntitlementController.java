package com.Application.AuthService.Controller;

import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.EntitlementSyncEvent;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UsageSyncEvent;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.Service.UserAccessControlService;
import com.Application.AuthService.repository.EntitlementSyncEventRepository;
import com.Application.AuthService.repository.UsageSyncEventRepository;
import com.Application.AuthService.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth/internal")
public class InternalEntitlementController {

    private static final Logger log = LoggerFactory.getLogger(InternalEntitlementController.class);

    private final UserRepository userRepository;
    private final EntitlementSyncEventRepository syncEventRepository;
    private final UsageSyncEventRepository usageSyncEventRepository;
    private final UserAccessControlService userAccessControlService;

    @org.springframework.beans.factory.annotation.Autowired
    public InternalEntitlementController(
            UserRepository userRepository,
            EntitlementSyncEventRepository syncEventRepository,
            UsageSyncEventRepository usageSyncEventRepository,
            UserAccessControlService userAccessControlService) {
        this.userRepository = userRepository;
        this.syncEventRepository = syncEventRepository;
        this.usageSyncEventRepository = usageSyncEventRepository;
        this.userAccessControlService = userAccessControlService;
    }

    public InternalEntitlementController(
            UserRepository userRepository,
            EntitlementSyncEventRepository syncEventRepository,
            UserAccessControlService userAccessControlService) {
        this(userRepository, syncEventRepository, null, userAccessControlService);
    }

    public InternalEntitlementController(
            UserRepository userRepository,
            EntitlementSyncEventRepository syncEventRepository) {
        this(userRepository, syncEventRepository, null, null);
    }

    public record EntitlementSyncRequest(
            String eventId,
            String userId,
            String eventType,
            String planCode,
            Long entitlementVersion,
            Instant expiresAt
    ) {}

    public record UsageSyncRequest(
            String eventId,
            String batchId,
            String userId,
            String planCode,
            long deltaRequests,
            long deltaInputTokens,
            long deltaOutputTokens,
            long deltaCachedTokens,
            BigDecimal deltaCostUsd,
            String currency,
            Instant periodStart,
            Instant periodEnd,
            Long usageVersion,
            Integer resumeUploadsUsed,
            Integer interviewSessionsUsed,
            Integer resumeQuotaLimit,
            Integer interviewQuotaLimit
    ) {
        public UsageSyncRequest(
                String eventId,
                String batchId,
                String userId,
                String planCode,
                long deltaRequests,
                long deltaInputTokens,
                long deltaOutputTokens,
                long deltaCachedTokens,
                BigDecimal deltaCostUsd,
                String currency,
                Instant periodStart,
                Instant periodEnd,
                Long usageVersion) {
            this(eventId, batchId, userId, planCode, deltaRequests, deltaInputTokens, deltaOutputTokens,
                    deltaCachedTokens, deltaCostUsd, currency, periodStart, periodEnd, usageVersion,
                    null, null, null, null);
        }
    }

    @PostMapping("/entitlements/sync")
    @Transactional
    public ResponseEntity<Map<String, Object>> syncEntitlement(@RequestBody EntitlementSyncRequest request) {
        if (request == null || request.eventId() == null || request.eventId().isBlank() || request.userId() == null) {
            return ResponseEntity.badRequest().body(Map.of("status", "INVALID_PAYLOAD"));
        }

        String eventId = request.eventId().trim();
        if (syncEventRepository.existsByEventId(eventId)) {
            return ResponseEntity.ok(Map.of("status", "DUPLICATE", "eventId", eventId));
        }

        UserEntity user = findUserLockedOrFallback(request.userId().trim());
        if (user == null) {
            return ResponseEntity.notFound().build();
        }

        long incomingVersion = request.entitlementVersion() != null ? request.entitlementVersion() : 0L;
        long currentVersion = user.getEntitlementVersion() != null ? user.getEntitlementVersion() : -1L;
        String resolvedPlan = request.planCode() != null ? request.planCode().trim().toUpperCase() : "FREE";

        try {
            syncEventRepository.save(EntitlementSyncEvent.builder()
                    .eventId(eventId)
                    .userId(request.userId().trim())
                    .eventType(request.eventType() != null ? request.eventType() : "ENTITLEMENT_SYNC")
                    .planCode(resolvedPlan)
                    .entitlementVersion(incomingVersion)
                    .build());
        } catch (DataIntegrityViolationException duplicate) {
            return ResponseEntity.ok(Map.of("status", "DUPLICATE", "eventId", eventId));
        }

        if (incomingVersion >= currentVersion) {
            user.setPlanCode(resolvedPlan);
            user.setEntitlementVersion(incomingVersion);
            user.setEntitlementExpiresAt(request.expiresAt() != null ? Timestamp.from(request.expiresAt()) : null);
            int defaultLimit = switch (resolvedPlan) {
                case "PRO" -> 10;
                case "PRO_PLUS" -> 50;
                default -> 3;
            };
            user.setResumeQuotaLimit(defaultLimit);
            user.setInterviewQuotaLimit(defaultLimit);
            userRepository.save(user);
        }

        log.info("[AUTH_ENTITLEMENT_SYNC] correlationId={} userId={} updateType={} planCode={} version={} status=SYNCED",
                eventId, request.userId(), request.eventType(), resolvedPlan, incomingVersion);
        return ResponseEntity.ok(Map.of("status", "SYNCED", "eventId", eventId));
    }

    @PostMapping("/usage/sync")
    @Transactional
    public ResponseEntity<Map<String, Object>> syncUsage(@RequestBody UsageSyncRequest request) {
        if (request == null || request.eventId() == null || request.eventId().isBlank()
                || request.userId() == null || request.userId().isBlank()
                || request.deltaRequests() < 0 || request.deltaInputTokens() < 0
                || request.deltaOutputTokens() < 0 || request.deltaCachedTokens() < 0
                || (request.deltaCostUsd() != null && request.deltaCostUsd().compareTo(BigDecimal.ZERO) < 0)) {
            return ResponseEntity.badRequest().body(Map.of("status", "INVALID_PAYLOAD"));
        }

        String eventId = request.eventId().trim();
        if (usageSyncEventRepository != null && usageSyncEventRepository.existsByEventId(eventId)) {
            return ResponseEntity.ok(Map.of("status", "DUPLICATE", "eventId", eventId));
        }

        UserEntity user = findUserLockedOrFallback(request.userId().trim());
        if (user == null) {
            return ResponseEntity.notFound().build();
        }

        BigDecimal deltaCost = request.deltaCostUsd() != null ? request.deltaCostUsd() : BigDecimal.ZERO;
        if (usageSyncEventRepository != null) {
            try {
                usageSyncEventRepository.save(UsageSyncEvent.builder()
                        .eventId(eventId)
                        .batchId(request.batchId())
                        .userId(request.userId().trim())
                        .planCode(request.planCode())
                        .deltaRequests(request.deltaRequests())
                        .deltaInputTokens(request.deltaInputTokens())
                        .deltaOutputTokens(request.deltaOutputTokens())
                        .deltaCachedTokens(request.deltaCachedTokens())
                        .deltaCostUsd(deltaCost)
                        .currency(request.currency() != null ? request.currency() : "USD")
                        .build());
            } catch (DataIntegrityViolationException duplicate) {
                return ResponseEntity.ok(Map.of("status", "DUPLICATE", "eventId", eventId));
            }
        }

        if (request.periodStart() != null && user.getUsagePeriodStart() != null
                && request.periodStart().isAfter(user.getUsagePeriodStart().toInstant())) {
            user.setAiRequestsUsed(0L);
            user.setAiTokensUsed(0L);
            user.setAiCostUsd(BigDecimal.ZERO);
        }

        long curReqs = user.getAiRequestsUsed() != null ? user.getAiRequestsUsed() : 0L;
        long curTokens = user.getAiTokensUsed() != null ? user.getAiTokensUsed() : 0L;
        BigDecimal curCost = user.getAiCostUsd() != null ? user.getAiCostUsd() : BigDecimal.ZERO;

        long deltaTokens = request.deltaInputTokens() + request.deltaOutputTokens();

        user.setAiRequestsUsed(curReqs + request.deltaRequests());
        user.setAiTokensUsed(curTokens + deltaTokens);
        user.setAiCostUsd(curCost.add(deltaCost));
        if (request.planCode() != null && !request.planCode().isBlank()
                && (user.getPlanCode() == null || user.getPlanCode().isBlank())) {
            user.setPlanCode(request.planCode().trim());
        }
        if (request.periodStart() != null) {
            user.setUsagePeriodStart(Timestamp.from(request.periodStart()));
        }
        if (request.periodEnd() != null) {
            user.setUsagePeriodEnd(Timestamp.from(request.periodEnd()));
        }
        if (request.resumeUploadsUsed() != null) {
            user.setResumeUploadsUsed(request.resumeUploadsUsed());
        }
        if (request.interviewSessionsUsed() != null) {
            user.setInterviewSessionsUsed(request.interviewSessionsUsed());
        }
        if (request.resumeQuotaLimit() != null) {
            user.setResumeQuotaLimit(request.resumeQuotaLimit());
        }
        if (request.interviewQuotaLimit() != null) {
            user.setInterviewQuotaLimit(request.interviewQuotaLimit());
        }
        long currentVer = user.getUsageSyncVersion() != null ? user.getUsageSyncVersion() : 0L;
        user.setUsageSyncVersion(request.usageVersion() != null ? Math.max(currentVer, request.usageVersion()) : currentVer + 1);
        userRepository.save(user);

        log.info("[AUTH_USAGE_SYNC] correlationId={} userId={} batchId={} deltaRequests={} deltaTokens={} deltaCost={} resumeUploadsUsed={} interviewSessionsUsed={} status=SYNCED",
                eventId, request.userId(), request.batchId(), request.deltaRequests(), deltaTokens, deltaCost,
                user.getResumeUploadsUsed(), user.getInterviewSessionsUsed());
        return ResponseEntity.ok(Map.of("status", "SYNCED", "eventId", eventId));
    }

    private UserEntity findUserLockedOrFallback(String userId) {
        return userRepository.findByUserIdForUpdate(userId)
                .or(() -> userRepository.findByUserId(userId))
                .orElse(null);
    }

    @GetMapping("/users")
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, Object>>> searchUsers(
            @RequestParam(defaultValue = "") String query) {
        List<UserEntity> users = userRepository.searchDirectory(query.trim(), PageRequest.of(0, 50));
        List<Map<String, Object>> result = users.stream().map(this::toInternalUserMap).toList();
        return ResponseEntity.ok(result);
    }

    @GetMapping("/users/{userId}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getUserById(@PathVariable String userId) {
        return userRepository.findByUserId(userId.trim())
                .map(u -> ResponseEntity.ok(toInternalUserMap(u)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/stats")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getStats() {
        Instant now = Instant.now();
        Instant todayStart = now.truncatedTo(ChronoUnit.DAYS);
        Instant weekStart = now.minus(7, ChronoUnit.DAYS);
        Instant monthStart = now.minus(30, ChronoUnit.DAYS);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalUsers", userRepository.count());
        stats.put("activeUsers", userRepository.countByEffectiveStatus(AccountStatus.ACTIVE));
        stats.put("blockedUsers", userRepository.countByEffectiveStatus(AccountStatus.BLOCKED));
        stats.put("suspendedUsers", userRepository.countByEffectiveStatus(AccountStatus.SUSPENDED));
        stats.put("deletedUsers", userRepository.countByEffectiveStatus(AccountStatus.DELETED));
        stats.put("verifiedUsers", userRepository.countVerifiedUsers());
        stats.put("newUsersToday", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(todayStart)));
        stats.put("newUsersThisWeek", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(weekStart)));
        stats.put("newUsersThisMonth", userRepository.countByCreatedAtGreaterThanEqual(Timestamp.from(monthStart)));
        stats.put("adminCount", userRepository.countByRole(Role.ROLE_ADMIN));
        stats.put("userCount", userRepository.countByRole(Role.ROLE_USER));

        Map<String, Long> planCounts = new LinkedHashMap<>();
        for (Object[] row : userRepository.countUsersByPlanCode()) {
            planCounts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        stats.put("planDistribution", planCounts);
        stats.put("registrationEnabled", userAccessControlService == null || userAccessControlService.isRegistrationEnabled());
        return ResponseEntity.ok(stats);
    }

    @PutMapping("/settings/registration")
    public ResponseEntity<Map<String, Object>> updateRegistrationSetting(@RequestBody Map<String, Object> body) {
        Object raw = body != null ? body.get("enabled") : null;
        boolean enabled = raw == null || Boolean.parseBoolean(String.valueOf(raw));
        if (userAccessControlService != null) {
            userAccessControlService.setRegistrationEnabled(enabled);
        }
        return ResponseEntity.ok(Map.of("registrationEnabled", enabled));
    }

    private Map<String, Object> toInternalUserMap(UserEntity u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", u.getUserId());
        m.put("username", u.getUsername());
        m.put("email", u.getEmail());
        m.put("role", u.getRole() != null ? u.getRole().name().replace("ROLE_", "") : "USER");
        m.put("roles", u.getRole() != null ? List.of(u.getRole().name()) : List.of("ROLE_USER"));
        m.put("status", u.effectiveStatus().name());
        m.put("statusReason", u.getStatusReason());
        m.put("provider", u.getProvider() != null ? u.getProvider().name() : "LOCAL");
        m.put("isAccountVerified", u.getIsAccountVerified());
        m.put("planCode", u.getPlanCode() != null ? u.getPlanCode() : "FREE");
        m.put("entitlementExpiresAt", u.getEntitlementExpiresAt());
        m.put("aiRequestsUsed", u.getAiRequestsUsed() != null ? u.getAiRequestsUsed() : 0L);
        m.put("aiTokensUsed", u.getAiTokensUsed() != null ? u.getAiTokensUsed() : 0L);
        m.put("aiCostUsd", u.getAiCostUsd() != null ? u.getAiCostUsd() : BigDecimal.ZERO);
        m.put("resumeUploadsUsed", u.getResumeUploadsUsed() != null ? u.getResumeUploadsUsed() : 0);
        m.put("interviewSessionsUsed", u.getInterviewSessionsUsed() != null ? u.getInterviewSessionsUsed() : 0);
        m.put("resumeQuotaLimit", u.getResumeQuotaLimit() != null ? u.getResumeQuotaLimit() : 3);
        m.put("interviewQuotaLimit", u.getInterviewQuotaLimit() != null ? u.getInterviewQuotaLimit() : 3);
        m.put("usagePeriodStart", u.getUsagePeriodStart());
        m.put("usagePeriodEnd", u.getUsagePeriodEnd());
        m.put("lastLoginAt", u.getLastLoginAt());
        m.put("createdAt", u.getCreatedAt());
        return m;
    }
}
