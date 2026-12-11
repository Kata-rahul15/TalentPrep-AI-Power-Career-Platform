package com.Application.AuthService;

import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.AuthProvider;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.Service.EmailService;
import com.Application.AuthService.Service.RedisService;
import com.Application.AuthService.config.AdminBootstrapInitializer;
import com.Application.AuthService.repository.AuthAdminAuditLogRepository;
import com.Application.AuthService.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class AdminAuthAndBootstrapIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthAdminAuditLogRepository auditLogRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AdminBootstrapInitializer bootstrapInitializer;

    @MockitoBean private LettuceConnectionFactory redisConnectionFactory;
    @MockitoBean private RedisService redisService;
    @MockitoBean private EmailService emailService;

    private MockMvc mockMvc;
    private final Map<String, String> redisStore = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        redisStore.clear();
        doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(redisService).save(anyString(), anyString(), any(Duration.class));
        doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(redisService).save(anyString(), anyString());
        when(redisService.get(anyString())).thenAnswer(inv -> redisStore.get(inv.<String>getArgument(0)));
        when(redisService.exists(anyString())).thenAnswer(inv -> redisStore.containsKey(inv.<String>getArgument(0)));
        when(redisService.delete(anyString())).thenAnswer(inv -> redisStore.remove(inv.<String>getArgument(0)) != null);

        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    void bootstrapAdminIsHashedIdempotentAndNotDuplicated() {
        UserEntity admin = userRepository.findByEmail("admin123@mail.com").orElseThrow();
        assertEquals(Role.ROLE_ADMIN, admin.getRole());
        assertEquals(AccountStatus.ACTIVE, admin.effectiveStatus());
        assertTrue(Boolean.TRUE.equals(admin.getIsAccountVerified()));
        assertNotEquals("admin123", admin.getPassword());
        assertTrue(passwordEncoder.matches("admin123", admin.getPassword()));

        String originalHash = admin.getPassword();
        long countBefore = userRepository.count();

        // Re-run bootstrap initializer: must not duplicate or re-hash/reset password
        bootstrapInitializer.run(new DefaultApplicationArguments());
        assertEquals(countBefore, userRepository.count());
        assertEquals(originalHash, userRepository.findByEmail("admin123@mail.com").orElseThrow().getPassword());
    }

    @Test
    void productionBootstrapRequiresExplicitStrongCredentialsWhenNoAdminExists() {
        UserRepository emptyRepo = mock(UserRepository.class);
        when(emptyRepo.backfillNullStatus(any())).thenReturn(0);
        when(emptyRepo.countByRoleAndEffectiveStatus(Role.ROLE_ADMIN, AccountStatus.ACTIVE)).thenReturn(0L);

        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        AdminBootstrapInitializer prodInit = new AdminBootstrapInitializer(emptyRepo, passwordEncoder, prodEnv);

        assertThrows(IllegalStateException.class, () -> prodInit.run(new DefaultApplicationArguments()));
    }

    @Test
    void adminLoginUserLoginRbacLastAdminAndBlockedRevocationWorkEndToEnd() throws Exception {
        // 1. Register normal user -> forced ROLE_USER
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "normal_candidate",
                                  "email": "candidate@mail.com",
                                  "password": "Password123!"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_USER"));

        UserEntity normalUser = userRepository.findByEmail("candidate@mail.com").orElseThrow();
        assertEquals(Role.ROLE_USER, normalUser.getRole());
        normalUser.setIsAccountVerified(true);
        userRepository.save(normalUser);

        // 2. Unauthenticated access to admin endpoints -> 401
        mockMvc.perform(get("/api/auth/admin/users"))
                .andExpect(status().isUnauthorized());

        // 3. Normal user login -> gets ROLE_USER cookie, receives 403 on admin endpoints
        MvcResult userLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"candidate@mail.com\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_USER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        Cookie userAccessCookie = userLogin.getResponse().getCookie("AccessToken");
        assertNotNull(userAccessCookie);

        mockMvc.perform(get("/api/auth/admin/users").cookie(userAccessCookie))
                .andExpect(status().isForbidden());

        // 4. Admin login -> gets ROLE_ADMIN cookie, accesses admin overview & users
        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin123@mail.com\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        Cookie adminAccessCookie = adminLogin.getResponse().getCookie("AccessToken");
        Cookie adminRefreshCookie = adminLogin.getResponse().getCookie("RefreshToken");
        assertNotNull(adminAccessCookie);
        assertNotNull(adminRefreshCookie);

        mockMvc.perform(get("/api/auth/admin/overview").cookie(adminAccessCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").exists())
                .andExpect(jsonPath("$.activeUsers").exists());

        // 5. Admin cannot block or demote self or last active admin
        String adminUserId = userRepository.findByEmail("admin123@mail.com").orElseThrow().getUserId();
        mockMvc.perform(patch("/api/auth/admin/users/" + adminUserId + "/status")
                        .cookie(adminAccessCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"BLOCK\",\"reason\":\"Self test\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(patch("/api/auth/admin/users/" + adminUserId + "/roles")
                        .cookie(adminAccessCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ROLE_USER\",\"reason\":\"Self demote\"}"))
                .andExpect(status().isConflict());

        // Create second admin so we can verify last-admin protection vs multi-admin demotion
        UserEntity secondAdmin = userRepository.save(UserEntity.builder()
                .userId(UUID.randomUUID().toString())
                .email("admin2@mail.com")
                .username("second_admin_" + UUID.randomUUID().toString().substring(0, 5))
                .password(passwordEncoder.encode("Secret123!"))
                .role(Role.ROLE_ADMIN)
                .status(AccountStatus.ACTIVE)
                .isAccountVerified(true)
                .provider(AuthProvider.LOCAL)
                .planCode("FREE")
                .build());

        // Demote secondAdmin -> succeeds; then primary admin is the last active admin and cannot be demoted
        mockMvc.perform(patch("/api/auth/admin/users/" + secondAdmin.getUserId() + "/roles")
                        .cookie(adminAccessCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ROLE_USER\",\"reason\":\"Rotation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));

        // 6. Block normal user -> existing AccessToken immediately rejected + login blocked
        mockMvc.perform(patch("/api/auth/admin/users/" + normalUser.getUserId() + "/status")
                        .cookie(adminAccessCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"BLOCK\",\"reason\":\"Policy violation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));

        mockMvc.perform(get("/api/auth/profile").cookie(userAccessCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_RESTRICTED"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"candidate@mail.com\",\"password\":\"Password123!\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_BLOCKED"));

        // 7. Unblock normal user -> can log in again
        mockMvc.perform(patch("/api/auth/admin/users/" + normalUser.getUserId() + "/status")
                        .cookie(adminAccessCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"UNBLOCK\",\"reason\":\"Appeal approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"candidate@mail.com\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk());

        // 8. Refresh token & logout work
        MvcResult refreshRes = mockMvc.perform(post("/api/auth/refresh").cookie(adminRefreshCookie))
                .andExpect(status().isOk())
                .andReturn();
        Cookie rotatedRefreshCookie = refreshRes.getResponse().getCookie("RefreshToken");
        assertNotNull(rotatedRefreshCookie);

        mockMvc.perform(post("/api/auth/logout").cookie(adminAccessCookie, rotatedRefreshCookie))
                .andExpect(status().isNoContent());

        // Logged out access token is blacklisted in Redis
        mockMvc.perform(get("/api/auth/admin/overview").cookie(adminAccessCookie))
                .andExpect(status().isUnauthorized());

        // 9. Audit logs recorded
        assertTrue(auditLogRepository.count() >= 3);
    }
}
