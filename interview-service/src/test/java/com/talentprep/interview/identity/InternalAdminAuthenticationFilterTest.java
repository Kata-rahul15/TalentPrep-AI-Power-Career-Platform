package com.talentprep.interview.identity;

import com.talentprep.interview.controller.InternalAdminInterviewController;
import com.talentprep.interview.repository.InterviewReportRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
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
        InterviewSessionRepository sessionRepo = mock(InterviewSessionRepository.class);
        InterviewReportRepository reportRepo = mock(InterviewReportRepository.class);
        when(sessionRepo.findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(any())).thenReturn(List.of());

        InternalAdminAuthenticationFilter filter = new InternalAdminAuthenticationFilter("shared-secret-token");
        InternalAdminInterviewController controller = new InternalAdminInterviewController(sessionRepo, reportRepo);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(filter)
                .build();

        // Spoofed X-Authenticated-User-Role without valid internal token -> 401
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Authenticated-User-Role", "ROLE_ADMIN"))
                .andExpect(status().isUnauthorized());

        // Wrong caller service -> 401
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Internal-Service-Name", "unknown-service")
                        .header("X-Internal-Service-Token", "shared-secret-token"))
                .andExpect(status().isUnauthorized());

        // Valid payment-service internal credential -> 200
        mvc.perform(get("/internal/admin/summary")
                        .header("X-Internal-Service-Name", "payment-service")
                        .header("X-Internal-Service-Token", "shared-secret-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSessions").exists());
    }
}
