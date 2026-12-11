package com.Resume.Ai.security;

import com.Resume.Ai.Repositories.ResumeEvaluationRepository;
import com.Resume.Ai.Repositories.ResumeJobMatchRepository;
import com.Resume.Ai.Repositories.ResumeRepository;
import com.Resume.Ai.agent.domain.ResumeAgentMessageRepository;
import com.Resume.Ai.controller.InternalAdminResumeController;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalAdminAuthenticationFilterTest {

    @Test
    void rejectsSpoofedRoleHeaderAndAllowsValidInternalPaymentServiceCredential() throws Exception {
        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        ResumeEvaluationRepository evalRepo = mock(ResumeEvaluationRepository.class);
        ResumeJobMatchRepository matchRepo = mock(ResumeJobMatchRepository.class);
        ResumeAgentMessageRepository msgRepo = mock(ResumeAgentMessageRepository.class);
        when(resumeRepo.findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(any())).thenReturn(List.of());

        InternalAdminAuthenticationFilter filter = new InternalAdminAuthenticationFilter("shared-secret-token");
        InternalAdminResumeController controller = new InternalAdminResumeController(resumeRepo, evalRepo, matchRepo, msgRepo);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(filter)
                .build();

        // Spoofed X-Authenticated-User-Role without valid internal token -> 401
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isUnauthorized());

        // Wrong internal token -> 401
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Internal-Service-Name", "payment-service")
                        .header("X-Internal-Service-Token", "wrong"))
                .andExpect(status().isUnauthorized());

        // Valid payment-service internal credential -> 200
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Internal-Service-Name", "payment-service")
                        .header("X-Internal-Service-Token", "shared-secret-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalResumes").exists());
    }
}
