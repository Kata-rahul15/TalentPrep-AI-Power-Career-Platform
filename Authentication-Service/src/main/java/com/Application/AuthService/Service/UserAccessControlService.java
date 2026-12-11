package com.Application.AuthService.Service;

import com.Application.AuthService.Entity.AccountStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserAccessControlService {

    public static final String USER_BLOCKED_PREFIX = "user:blocked:";
    public static final String USER_REVOKED_AFTER_PREFIX = "user:revoked_after:";
    public static final String REGISTRATION_ENABLED_KEY = "platform:setting:registration_enabled";

    private final RedisService redisService;

    public void markUserRestricted(String userId, AccountStatus status) {
        if (userId == null || userId.isBlank()) return;
        try {
            redisService.save(USER_BLOCKED_PREFIX + userId.trim(), status.name());
            redisService.save(USER_REVOKED_AFTER_PREFIX + userId.trim(),
                    Long.toString(Instant.now().getEpochSecond()),
                    Duration.ofMinutes(20));
        } catch (RuntimeException ex) {
            log.warn("Failed to write user restriction key to Redis for userId={}: {}", userId, ex.getMessage());
        }
    }

    public void clearUserRestriction(String userId) {
        if (userId == null || userId.isBlank()) return;
        try {
            redisService.delete(USER_BLOCKED_PREFIX + userId.trim());
        } catch (RuntimeException ex) {
            log.warn("Failed to clear user restriction key in Redis for userId={}: {}", userId, ex.getMessage());
        }
    }

    public void revokeActiveSessions(String userId) {
        if (userId == null || userId.isBlank()) return;
        try {
            redisService.save(USER_REVOKED_AFTER_PREFIX + userId.trim(),
                    Long.toString(Instant.now().getEpochSecond()),
                    Duration.ofMinutes(20));
        } catch (RuntimeException ex) {
            log.warn("Failed to write session revocation timestamp to Redis for userId={}: {}", userId, ex.getMessage());
        }
    }

    public boolean isUserBlockedInRedis(String userId) {
        if (userId == null || userId.isBlank()) return false;
        try {
            return redisService.exists(USER_BLOCKED_PREFIX + userId.trim());
        } catch (RuntimeException ex) {
            log.warn("Redis unavailable while checking user block state: {}", ex.getMessage());
            return false;
        }
    }

    public boolean isTokenRevokedForUser(String userId, Date issuedAt) {
        if (userId == null || userId.isBlank()) return false;
        try {
            String raw = redisService.get(USER_REVOKED_AFTER_PREFIX + userId.trim());
            if (raw == null || raw.isBlank()) return false;
            long revokedAfterEpoch = Long.parseLong(raw.trim());
            long tokenIssuedEpoch = issuedAt != null ? issuedAt.toInstant().getEpochSecond() : 0L;
            return tokenIssuedEpoch <= revokedAfterEpoch;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public boolean isRegistrationEnabled() {
        try {
            String val = redisService.get(REGISTRATION_ENABLED_KEY);
            if (val == null || val.isBlank()) {
                return true;
            }
            return !"false".equalsIgnoreCase(val.trim());
        } catch (RuntimeException ex) {
            return true;
        }
    }

    public void setRegistrationEnabled(boolean enabled) {
        try {
            redisService.save(REGISTRATION_ENABLED_KEY, Boolean.toString(enabled));
        } catch (RuntimeException ex) {
            log.warn("Failed to persist registration toggle in Redis: {}", ex.getMessage());
        }
    }
}
