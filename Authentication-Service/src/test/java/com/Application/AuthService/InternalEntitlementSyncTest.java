package com.Application.AuthService;

import com.Application.AuthService.Controller.InternalEntitlementController;
import com.Application.AuthService.Entity.EntitlementSyncEvent;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UsageSyncEvent;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.Security.InternalServiceAuthenticationFilter;
import com.Application.AuthService.repository.EntitlementSyncEventRepository;
import com.Application.AuthService.repository.UsageSyncEventRepository;
import com.Application.AuthService.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalEntitlementSyncTest {

    @Test
    void filterRejectsInvalidTokenAndAllowsValidPaymentServiceToken() throws Exception {
        InternalServiceAuthenticationFilter filter = new InternalServiceAuthenticationFilter("auth-secret-123");

        MockHttpServletRequest badReq = new MockHttpServletRequest("POST", "/api/auth/internal/entitlements/sync");
        badReq.addHeader("X-Internal-Service-Name", "payment-service");
        badReq.addHeader("X-Internal-Service-Token", "wrong");
        MockHttpServletResponse badRes = new MockHttpServletResponse();
        filter.doFilter(badReq, badRes, new MockFilterChain());
        assertEquals(401, badRes.getStatus());

        MockHttpServletRequest badUsageReq = new MockHttpServletRequest("POST", "/api/auth/internal/usage/sync");
        badUsageReq.addHeader("X-Internal-Service-Name", "payment-service");
        badUsageReq.addHeader("X-Internal-Service-Token", "wrong");
        MockHttpServletResponse badUsageRes = new MockHttpServletResponse();
        filter.doFilter(badUsageReq, badUsageRes, new MockFilterChain());
        assertEquals(401, badUsageRes.getStatus());

        MockHttpServletRequest okReq = new MockHttpServletRequest("POST", "/api/auth/internal/usage/sync");
        okReq.addHeader("X-Internal-Service-Name", "payment-service");
        okReq.addHeader("X-Internal-Service-Token", "auth-secret-123");
        MockHttpServletResponse okRes = new MockHttpServletResponse();
        MockFilterChain chain = Mockito.spy(new MockFilterChain());
        filter.doFilter(okReq, okRes, chain);
        assertEquals(200, okRes.getStatus());
        verify(chain).doFilter(okReq, okRes);
    }

    @Test
    void syncUpdatesUserEntitlementAndUsageIdempotently() throws Exception {
        UserRepository userRepo = mock(UserRepository.class);
        EntitlementSyncEventRepository eventRepo = mock(EntitlementSyncEventRepository.class);
        UsageSyncEventRepository usageRepo = mock(UsageSyncEventRepository.class);
        InternalEntitlementController controller = new InternalEntitlementController(userRepo, eventRepo, usageRepo, null);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        UserEntity user = UserEntity.builder()
                .userId("11111111-1111-1111-1111-111111111111")
                .email("candidate@talentprep.io")
                .username("candidate1")
                .role(Role.ROLE_USER)
                .isAccountVerified(true)
                .planCode("FREE")
                .entitlementVersion(0L)
                .aiRequestsUsed(0L)
                .aiTokensUsed(0L)
                .aiCostUsd(BigDecimal.ZERO)
                .build();

        when(eventRepo.existsByEventId("evt-1")).thenReturn(false).thenReturn(true);
        when(usageRepo.existsByEventId("usage-evt-1")).thenReturn(false).thenReturn(true);
        when(userRepo.findByUserId("11111111-1111-1111-1111-111111111111")).thenReturn(Optional.of(user));
        when(userRepo.searchDirectory(eq("candidate"), any())).thenReturn(List.of(user));

        String payload = """
                {
                  "eventId": "evt-1",
                  "userId": "11111111-1111-1111-1111-111111111111",
                  "eventType": "SUBSCRIPTION_ACTIVATED",
                  "planCode": "PRO",
                  "entitlementVersion": 2,
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plusSeconds(86400).toString());

        mvc.perform(post("/api/auth/internal/entitlements/sync")
                        .contentType("application/json")
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SYNCED"));

        assertEquals("PRO", user.getPlanCode());
        assertEquals(2L, user.getEntitlementVersion());
        verify(eventRepo, times(1)).save(any(EntitlementSyncEvent.class));

        // Duplicate entitlement event ignored
        mvc.perform(post("/api/auth/internal/entitlements/sync")
                        .contentType("application/json")
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"));

        // Usage sync applies delta once
        String usagePayload = """
                {
                  "eventId": "usage-evt-1",
                  "batchId": "batch-1",
                  "userId": "11111111-1111-1111-1111-111111111111",
                  "planCode": "PRO",
                  "deltaRequests": 3,
                  "deltaInputTokens": 4000,
                  "deltaOutputTokens": 1000,
                  "deltaCachedTokens": 200,
                  "deltaCostUsd": 0.00140000,
                  "currency": "USD",
                  "usageVersion": 1
                }
                """;

        mvc.perform(post("/api/auth/internal/usage/sync")
                        .contentType("application/json")
                        .content(usagePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SYNCED"));

        assertEquals(3L, user.getAiRequestsUsed());
        assertEquals(5000L, user.getAiTokensUsed());
        assertEquals(0, new BigDecimal("0.00140000").compareTo(user.getAiCostUsd()));
        verify(usageRepo, times(1)).save(any(UsageSyncEvent.class));

        // Duplicate usage sync ignored without double counting
        mvc.perform(post("/api/auth/internal/usage/sync")
                        .contentType("application/json")
                        .content(usagePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"));
        assertEquals(3L, user.getAiRequestsUsed());
        assertEquals(5000L, user.getAiTokensUsed());

        // User directory search includes usage & quota projections
        mvc.perform(get("/api/auth/internal/users").param("query", "candidate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("candidate@talentprep.io"))
                .andExpect(jsonPath("$[0].planCode").value("PRO"))
                .andExpect(jsonPath("$[0].aiRequestsUsed").value(3))
                .andExpect(jsonPath("$[0].aiTokensUsed").value(5000));

        // Quota projection sync updates resumeUploadsUsed and interviewSessionsUsed idempotently
        when(usageRepo.existsByEventId("quota-evt-1")).thenReturn(false).thenReturn(true);
        String quotaUsagePayload = """
                {
                  "eventId": "quota-evt-1",
                  "batchId": "quota-RESUME_UPLOAD",
                  "userId": "11111111-1111-1111-1111-111111111111",
                  "planCode": "PRO",
                  "deltaRequests": 0,
                  "deltaInputTokens": 0,
                  "deltaOutputTokens": 0,
                  "deltaCachedTokens": 0,
                  "deltaCostUsd": 0,
                  "currency": "USD",
                  "usageVersion": 2,
                  "resumeUploadsUsed": 1,
                  "interviewSessionsUsed": 0,
                  "resumeQuotaLimit": 10,
                  "interviewQuotaLimit": 10
                }
                """;
        mvc.perform(post("/api/auth/internal/usage/sync")
                        .contentType("application/json")
                        .content(quotaUsagePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SYNCED"));

        assertEquals(1, user.getResumeUploadsUsed());
        assertEquals(10, user.getResumeQuotaLimit());
        assertEquals(3L, user.getAiRequestsUsed());
    }
}
