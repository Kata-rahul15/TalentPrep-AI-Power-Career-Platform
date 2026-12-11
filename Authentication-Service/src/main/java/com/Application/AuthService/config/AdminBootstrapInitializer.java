package com.Application.AuthService.config;

import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.AuthProvider;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "auth.admin-bootstrap.enabled", havingValue = "true", matchIfMissing = true)
public class AdminBootstrapInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    @Value("${auth.admin-bootstrap.email:}")
    private String bootstrapEmail;

    @Value("${auth.admin-bootstrap.password:}")
    private String bootstrapPassword;

    @Value("${auth.admin-bootstrap.username:Platform Admin}")
    private String bootstrapUsername;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        int backfilled = userRepository.backfillNullStatus(AccountStatus.ACTIVE);
        if (backfilled > 0) {
            log.info("Backfilled {} user record(s) with default ACTIVE account status.", backfilled);
        }

        boolean isProd = environment.acceptsProfiles(Profiles.of("prod", "production"));
        String normalizedEmail = bootstrapEmail == null ? "" : bootstrapEmail.trim().toLowerCase();
        String rawPassword = bootstrapPassword == null ? "" : bootstrapPassword;

        if (isProd) {
            boolean hasActiveAdmin = userRepository.countByRoleAndEffectiveStatus(Role.ROLE_ADMIN, AccountStatus.ACTIVE) > 0;
            if (normalizedEmail.isBlank() || rawPassword.isBlank() || "admin123".equals(rawPassword) || rawPassword.length() < 8) {
                if (hasActiveAdmin) {
                    log.info("Production admin bootstrap skipped: active administrator already exists and bootstrap override is not set.");
                    return;
                }
                throw new IllegalStateException(
                        "Production deployment requires explicit ADMIN_BOOTSTRAP_EMAIL and a strong non-default ADMIN_BOOTSTRAP_PASSWORD (>= 8 chars).");
            }
        }

        if (normalizedEmail.isBlank() || rawPassword.isBlank()) {
            log.info("Admin bootstrap skipped because bootstrap email or password is not configured.");
            return;
        }

        Optional<UserEntity> existing = userRepository.findByEmail(normalizedEmail);
        if (existing.isPresent()) {
            UserEntity user = existing.get();
            // Never reset existing password or create duplicates on restart.
            if (user.getStatus() == null) {
                user.setStatus(AccountStatus.ACTIVE);
                userRepository.save(user);
            }
            log.info("Bootstrap admin check complete: account already exists (role={}).", user.getRole());
            return;
        }

        String desiredUsername = (bootstrapUsername == null || bootstrapUsername.isBlank())
                ? "Platform Admin"
                : bootstrapUsername.trim();
        if (userRepository.existsByUsername(desiredUsername)) {
            desiredUsername = desiredUsername + "-" + UUID.randomUUID().toString().substring(0, 6);
        }

        UserEntity admin = UserEntity.builder()
                .userId(UUID.randomUUID().toString())
                .email(normalizedEmail)
                .username(desiredUsername)
                .password(passwordEncoder.encode(rawPassword))
                .role(Role.ROLE_ADMIN)
                .status(AccountStatus.ACTIVE)
                .isAccountVerified(true)
                .provider(AuthProvider.LOCAL)
                .planCode("FREE")
                .build();

        userRepository.save(admin);
        log.info("Provisioned initial ROLE_ADMIN account for bootstrap administration.");
    }
}
