package com.talentprep.payment;

import com.talentprep.payment.security.GatewayIdentityFilter;
import com.talentprep.payment.security.InternalServiceAuthenticationFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class PaymentSecurityMvcTest {

    @Autowired private WebApplicationContext context;
    @Autowired private InternalServiceAuthenticationFilter internalFilter;
    @Autowired private GatewayIdentityFilter gatewayFilter;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(internalFilter, gatewayFilter)
                .build();
    }

    @Test
    void enforcesGatewayAdminAndInternalSecurityBoundaries() throws Exception {
        // Public plans endpoint accessible
        mockMvc.perform(get("/api/payments/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plans").isArray());

        // Missing gateway identity -> 401
        mockMvc.perform(get("/api/payments/billing"))
                .andExpect(status().isUnauthorized());

        // Regular user accessing admin overview -> 403
        mockMvc.perform(get("/api/admin/billing/overview")
                        .header("X-Authenticated-User-Id", UUID.randomUUID().toString())
                        .header("X-Authenticated-User-Role", "USER"))
                .andExpect(status().isForbidden());

        // Admin user accessing admin overview -> 200
        mockMvc.perform(get("/api/admin/billing/overview")
                        .header("X-Authenticated-User-Id", UUID.randomUUID().toString())
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAiTokens").exists());

        // Normal user cannot access new admin endpoints -> 403
        String normalId = UUID.randomUUID().toString();
        for (String adminEndpoint : new String[]{
                "/api/admin/billing/subscriptions",
                "/api/admin/billing/analytics",
                "/api/admin/billing/settings",
                "/api/admin/billing/transactions/export"
        }) {
            mockMvc.perform(get(adminEndpoint)
                            .header("X-Authenticated-User-Id", normalId)
                            .header("X-Authenticated-User-Role", "USER"))
                    .andExpect(status().isForbidden());
        }

        // Admin can read & update platform settings -> 200 + audit logged
        String adminId = UUID.randomUUID().toString();
        mockMvc.perform(get("/api/admin/billing/settings")
                        .header("X-Authenticated-User-Id", adminId)
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationEnabled").exists());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/billing/settings")
                        .header("X-Authenticated-User-Id", adminId)
                        .header("X-Authenticated-User-Email", "admin123@mail.com")
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aiMonthlyCostAlertUsd\":\"150.00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiMonthlyCostAlertUsd").value("150.00"));

        mockMvc.perform(get("/api/admin/billing/analytics")
                        .param("range", "7d")
                        .header("X-Authenticated-User-Id", adminId)
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentSuccessRate").exists());

        mockMvc.perform(get("/api/admin/billing/audit-logs")
                        .param("action", "UPDATE_PLATFORM_SETTINGS")
                        .header("X-Authenticated-User-Id", adminId)
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].action").value("UPDATE_PLATFORM_SETTINGS"));

        // Internal usage without valid token -> 401
        mockMvc.perform(post("/internal/payments/usage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        // Internal usage with valid token -> 202
        String usageJson = String.format("""
                {
                  "usageId": "mvc-usage-%s",
                  "userId": "%s",
                  "sourceService": "RESUME_RAG_SERVICE",
                  "featureName": "RESUME_ANALYSIS",
                  "operationName": "ANALYZE",
                  "provider": "GROQ",
                  "model": "openai/gpt-oss-120b",
                  "inputTokens": 1200,
                  "outputTokens": 400,
                  "cachedInputTokens": 0,
                  "callSucceeded": true,
                  "usageTimestamp": "2026-12-03T10:30:00Z"
                }
                """, UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/internal/payments/usage")
                        .header("X-Internal-Service-Name", "resume-rag-service")
                        .header("X-Internal-Service-Token", "test-internal-token-123456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usageJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }
}
