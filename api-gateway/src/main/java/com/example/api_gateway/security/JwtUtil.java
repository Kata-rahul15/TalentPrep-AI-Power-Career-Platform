package com.example.api_gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);
    // Keep the existing key prefix so current logout revocations remain effective.
    private static final String BLACKLIST_PREFIX = "blacklist :";
    private static final String USER_BLOCKED_PREFIX = "user:blocked:";
    private static final String USER_REVOKED_AFTER_PREFIX = "user:revoked_after:";

    private final String secretKey;
    private final ReactiveJwtDecoder jwtDecoder;
    private final ReactiveStringRedisTemplate redisTemplate;

    public JwtUtil(@Value("${jwt.secret.key:}") String secretKey,
                   @Autowired(required = false) ReactiveStringRedisTemplate redisTemplate) {
        this.secretKey = secretKey;
        this.redisTemplate = redisTemplate;
        if (secretKey != null && !secretKey.isBlank()) {
            SecretKeySpec keySpec = new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            this.jwtDecoder = NimbusReactiveJwtDecoder.withSecretKey(keySpec)
                    .macAlgorithm(MacAlgorithm.HS256)
                    .build();
        } else {
            this.jwtDecoder = null;
            log.warn("JWT secret key (jwt.secret.key / JWT_SECRET_KEY) is not configured.");
        }
    }

    public Mono<Jwt> validateToken(String token) {
        if (jwtDecoder == null) {
            log.error("JWT validation attempted, but JWT secret key is not configured.");
            return Mono.error(new IllegalStateException("JWT secret key is not configured"));
        }
        return isBlacklisted(token)
                .flatMap(blacklisted -> {
                    if (Boolean.TRUE.equals(blacklisted)) {
                        log.debug("JWT validation failed: Token is blacklisted in Redis.");
                        return Mono.error(new IllegalArgumentException("Token has been revoked"));
                    }
                    return jwtDecoder.decode(token);
                })
                .flatMap(this::verifyUserNotRestricted);
    }

    private Mono<Jwt> verifyUserNotRestricted(Jwt jwt) {
        if (redisTemplate == null) {
            return Mono.just(jwt);
        }
        Object userIdClaim = jwt.getClaim("userId");
        String userId = userIdClaim == null ? null : userIdClaim.toString().trim();
        if (userId == null || userId.isBlank()) {
            return Mono.just(jwt);
        }

        return redisTemplate.opsForValue().multiGet(List.of(
                        USER_BLOCKED_PREFIX + userId,
                        USER_REVOKED_AFTER_PREFIX + userId
                ))
                .onErrorMap(ex -> {
                    log.error("Cannot verify user restriction state in Redis", ex);
                    return new TokenRevocationStoreUnavailableException(ex);
                })
                .flatMap(values -> {
                    String blockedVal = values.size() > 0 ? values.get(0) : null;
                    String revokedAfterVal = values.size() > 1 ? values.get(1) : null;
                    if (blockedVal != null && !blockedVal.isBlank()) {
                        return Mono.error(new UserRestrictedException("Account access has been restricted."));
                    }
                    if (revokedAfterVal != null && !revokedAfterVal.isBlank()) {
                        try {
                            long revokedAfterEpoch = Long.parseLong(revokedAfterVal.trim());
                            Instant issuedAt = jwt.getIssuedAt();
                            long issuedEpoch = issuedAt != null ? issuedAt.getEpochSecond() : 0L;
                            if (issuedEpoch <= revokedAfterEpoch) {
                                return Mono.error(new IllegalArgumentException("Session has been revoked"));
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    return Mono.just(jwt);
                });
    }

    public Mono<Boolean> isRedisHealthy() {
        if (redisTemplate == null) {
            return Mono.just(false);
        }
        return redisTemplate.hasKey("health:ping")
                .map(ignored -> true)
                .onErrorReturn(false);
    }

    public Mono<Boolean> isBlacklisted(String token) {
        if (redisTemplate == null) {
            return Mono.error(new TokenRevocationStoreUnavailableException(
                    new IllegalStateException("Redis template is not configured")));
        }
        return redisTemplate.hasKey(BLACKLIST_PREFIX + token)
                .onErrorMap(ex -> {
                    log.error("Cannot verify token revocation state in Redis", ex);
                    return new TokenRevocationStoreUnavailableException(ex);
                });
    }
}
