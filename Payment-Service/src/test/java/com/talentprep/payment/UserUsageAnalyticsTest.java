package com.talentprep.payment;

import com.talentprep.payment.dto.internal.IngestUsageRequest;
import com.talentprep.payment.dto.response.AiUsageRecordResponse;
import com.talentprep.payment.dto.response.UsageSummaryResponse;
import com.talentprep.payment.entity.AiUsageRecord;
import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import com.talentprep.payment.repository.AiUsageRecordRepository;
import com.talentprep.payment.security.GatewayIdentityFilter;
import com.talentprep.payment.service.UsageIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class UserUsageAnalyticsTest {

    @Autowired private UsageIngestionService usageService;
    @Autowired private AiUsageRecordRepository usageRepository;
    @Autowired private WebApplicationContext context;
    @Autowired private GatewayIdentityFilter gatewayFilter;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        usageRepository.deleteAll();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(gatewayFilter)
                .build();
    }

    @Test
    void summaryComputesFiveCategoryBreakdownDailyTrendAndNeverFabricatesUnpricedCosts() throws Exception {
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant yesterday = now.minus(1, ChronoUnit.DAYS);

        usageService.ingestSingle(new IngestUsageRequest(
                "res-a-" + UUID.randomUUID(), userId, "RESUME_RAG_SERVICE", "RESUME_ANALYSIS", "ANALYZE_AND_ATS",
                "r1", null, null, null, null, null, "res-1", "GROQ", "openai/gpt-oss-120b",
                2000L, 500L, 0L, 0L, 2500L, null,
                new BigDecimal("0.00030000"), new BigDecimal("0.00030000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00060000"), "USD", "v1-2026-12", "CALCULATED", now, 200L, "PROVIDER_USAGE", true, now));

        usageService.ingestSingle(new IngestUsageRequest(
                "res-emb-" + UUID.randomUUID(), userId, "RESUME_RAG_SERVICE", "RESUME_EMBEDDING", "INDEX_RESUME_CHUNKS",
                "r2", null, null, null, null, null, "res-1", "GOOGLE", "gemini-embedding-001",
                4000L, 0L, 0L, 0L, 4000L, null,
                new BigDecimal("0.00010000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00010000"), "USD", "v1-2026-12", "CALCULATED", now, 100L, "PROVIDER_USAGE", true, now));

        usageService.ingestSingle(new IngestUsageRequest(
                "res-ag-" + UUID.randomUUID(), userId, "RESUME_RAG_SERVICE", "AI_CAREER_AGENT", "CAREER_AGENT_CHAT",
                "r3", null, null, null, null, null, "res-1", "GROQ", "qwen/qwen3.8-27b",
                1000L, 200L, 0L, 0L, 1200L, null,
                new BigDecimal("0.00020000"), new BigDecimal("0.00012000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00032000"), "USD", "v1-2026-12", "CALCULATED", yesterday, 150L, "PROVIDER_USAGE", true, yesterday));

        usageService.ingestSingle(new IngestUsageRequest(
                "int-q-" + UUID.randomUUID(), userId, "INTERVIEW_SERVICE", "AI_INTERVIEW", "ANSWER_EVALUATION",
                "r4", "sess-1", "sess-1", null, null, null, null, "GROQ", "qwen/qwen3.8-27b",
                3000L, 500L, 0L, 0L, 3500L, null,
                new BigDecimal("0.00060000"), new BigDecimal("0.00030000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00090000"), "USD", "v1-2026-12", "CALCULATED", now, 220L, "PROVIDER_USAGE", true, now));

        // Unpriced / Other AI operation (historical missing pricing -> null cost, must NOT be fabricated)
        usageRepository.save(AiUsageRecord.builder()
                .usageId("res-other-unpriced-" + UUID.randomUUID())
                .userId(userId)
                .sourceService("RESUME_RAG_SERVICE")
                .featureName("JOB_MATCHING")
                .operationName("EVALUATE_MATCH")
                .provider("GROQ")
                .model("legacy-model")
                .inputTokens(500L)
                .outputTokens(100L)
                .cachedInputTokens(0L)
                .totalTokens(600L)
                .costAmount(null)
                .costCurrency("USD")
                .costStatus(CostStatus.UNPRICED)
                .calculationStatus("UNPRICED")
                .batchStatus(UsageBatchStatus.RECEIVED)
                .usageTimestamp(now)
                .build());

        UsageSummaryResponse summary = usageService.getUserUsageSummary(userId);
        assertThat(summary.totalAiRequests()).isEqualTo(5);
        assertThat(summary.pricedRequests()).isEqualTo(4);
        assertThat(summary.unpricedRequests()).isEqualTo(1);
        assertThat(summary.estimatedCostUsd()).isEqualByComparingTo(new BigDecimal("0.00192000"));
        assertThat(summary.usdToInrRate()).isEqualByComparingTo(new BigDecimal("85.00"));
        assertThat(summary.spendingByCategory()).hasSize(5);
        assertThat(summary.spendingByCategory())
                .extracting(UsageSummaryResponse.FeatureSpendingItem::categoryKey)
                .containsExactly("RESUME_ANALYSIS", "CAREER_AGENT", "INTERVIEW_AI", "RESUME_EMBEDDINGS", "OTHER_AI_OPERATIONS");
        assertThat(summary.dailyTrend()).isNotEmpty();

        // Filter history by category & date
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Page<AiUsageRecordResponse> interviewOnly = usageService.getUserUsageHistory(
                userId, "INTERVIEW_AI", today, today, PageRequest.of(0, 20));
        assertThat(interviewOnly.getTotalElements()).isEqualTo(1);
        AiUsageRecordResponse item = interviewOnly.getContent().get(0);
        assertThat(item.inputCost()).isEqualByComparingTo(new BigDecimal("0.00060000"));
        assertThat(item.outputCost()).isEqualByComparingTo(new BigDecimal("0.00030000"));
        assertThat(item.costAmount()).isEqualByComparingTo(new BigDecimal("0.00090000"));

        // Verify HTTP endpoints with gateway header
        mockMvc.perform(get("/api/payments/usage")
                        .header("X-Authenticated-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedCostUsd").value(0.00192))
                .andExpect(jsonPath("$.spendingByCategory.length()").value(5))
                .andExpect(jsonPath("$.dailyTrend").isArray());

        mockMvc.perform(get("/api/payments/usage/history")
                        .param("feature", "OTHER_AI_OPERATIONS")
                        .header("X-Authenticated-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].costAmount").doesNotExist())
                .andExpect(jsonPath("$.content[0].costStatus").value("UNPRICED"));
    }
}
