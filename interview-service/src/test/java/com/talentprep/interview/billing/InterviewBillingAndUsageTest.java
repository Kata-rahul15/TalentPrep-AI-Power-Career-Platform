package com.talentprep.interview.billing;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InterviewBillingAndUsageTest {

    private InterviewAiUsageOutboxRepository outboxRepository;
    private InterviewPaymentClient paymentClient;
    private InterviewBillingProperties billingProperties;
    private InterviewAiPricingProperties pricingProperties;
    private AiCostCalculationService costCalculationService;
    private InterviewAiUsageOutboxService outboxService;

    @BeforeEach
    void setUp() {
        Map<UUID, InterviewAiUsageOutbox> store = new java.util.concurrent.ConcurrentHashMap<>();
        outboxRepository = mock(InterviewAiUsageOutboxRepository.class);
        when(outboxRepository.save(any(InterviewAiUsageOutbox.class))).thenAnswer(inv -> {
            InterviewAiUsageOutbox row = inv.getArgument(0);
            if (row.getId() == null) row.setId(UUID.randomUUID());
            store.put(row.getId(), row);
            return row;
        });
        when(outboxRepository.findById(any(UUID.class))).thenAnswer(inv ->
                java.util.Optional.ofNullable(store.get(inv.getArgument(0))));
        paymentClient = mock(InterviewPaymentClient.class);

        billingProperties = new InterviewBillingProperties();
        billingProperties.setInternalToken("test-token");
        billingProperties.setUsageReportingEnabled(true);
        billingProperties.setCostCalculationAsyncEnabled(false);

        pricingProperties = new InterviewAiPricingProperties();
        InterviewAiPricingProperties.ModelRate qwen = new InterviewAiPricingProperties.ModelRate();
        qwen.setProvider("GROQ");
        qwen.setModel("qwen/qwen3.8-27b");
        qwen.setInputRatePerMillion(new BigDecimal("0.20000000"));
        qwen.setOutputRatePerMillion(new BigDecimal("0.60000000"));
        qwen.setCachedInputRatePerMillion(new BigDecimal("0.05000000"));
        qwen.setCurrency("USD");
        qwen.setPricingVersion("v1-2026-12");
        qwen.setEffectiveDate(Instant.parse("2026-01-01T00:00:00Z"));
        pricingProperties.setModels(List.of(qwen));

        costCalculationService = new AiCostCalculationService(pricingProperties, outboxRepository, billingProperties);
        outboxService = new InterviewAiUsageOutboxService(outboxRepository, paymentClient, billingProperties);
        outboxService.setCostCalculationService(costCalculationService);
    }

    @AfterEach
    void cleanContext() {
        InterviewAiUsageContext.clear();
    }

    @Test
    void advisorCapturesAndCalculatesEachDistinctInterviewCallPerAnswer() {
        InterviewAiUsageCaptureAdvisor advisor = new InterviewAiUsageCaptureAdvisor(outboxService);
        UUID userId = UUID.randomUUID();
        UUID interviewId = UUID.randomUUID();
        UUID answerId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        // 1. Answer evaluation call
        CallAdvisorChain evalChain = mockChain("qwen/qwen3.8-27b", 2200, 480, 200L);
        InterviewAiUsageContext.supplyWith(
                userId, interviewId, answerId, questionId, taskId,
                "AI_INTERVIEW", "ANSWER_EVALUATION", "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("evaluate"), Map.of()), evalChain)
        );

        // 2. Follow-up decision call
        CallAdvisorChain followUpChain = mockChain("qwen/qwen3.8-27b", 1200, 150, 0L);
        InterviewAiUsageContext.supplyWith(
                userId, interviewId, answerId, questionId, UUID.randomUUID(),
                "AI_INTERVIEW", "FOLLOW_UP_DECISION", "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("followup"), Map.of()), followUpChain)
        );

        // 3. Next main question preparation call
        CallAdvisorChain nextMainChain = mockChain("qwen/qwen3.8-27b", 1800, 320, 0L);
        InterviewAiUsageContext.supplyWith(
                userId, interviewId, null, questionId, UUID.randomUUID(),
                "AI_INTERVIEW", "NEXT_QUESTION_PREPARATION", "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("next"), Map.of()), nextMainChain)
        );

        var captor = org.mockito.ArgumentCaptor.forClass(InterviewAiUsageOutbox.class);
        verify(outboxRepository, atLeast(3)).save(captor.capture());

        List<InterviewAiUsageOutbox> entries = captor.getAllValues();
        Set<String> usageIds = new HashSet<>();
        for (InterviewAiUsageOutbox e : entries) {
            usageIds.add(e.getUsageId());
            assertEquals(interviewId.toString(), e.getInterviewId());
            assertEquals("CALCULATED", e.getCalculationStatus());
        }
        assertEquals(3, usageIds.size());
        assertTrue(entries.stream().anyMatch(e -> "ANSWER_EVALUATION".equals(e.getOperationName()) && answerId.toString().equals(e.getAnswerId())));
        assertTrue(entries.stream().anyMatch(e -> "FOLLOW_UP_DECISION".equals(e.getOperationName())));
        assertTrue(entries.stream().anyMatch(e -> "NEXT_QUESTION_PREPARATION".equals(e.getOperationName())));

        // Verify eval cost: uncached = 2000 * 0.20 / 1M = 0.0004; cached = 200 * 0.05 / 1M = 0.00001; output = 480 * 0.60 / 1M = 0.000288
        InterviewAiUsageOutbox evalRow = entries.stream()
                .filter(e -> "ANSWER_EVALUATION".equals(e.getOperationName()))
                .findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("0.00069800").compareTo(evalRow.getTotalCost()));
    }

    @Test
    void asyncWorkerContextPropagatesAndCleansUpWithoutLeakage() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID interviewId = UUID.randomUUID();

        Runnable wrapped = InterviewAiUsageContext.supplyWith(
                userId, interviewId, null, null, null,
                "AI_INTERVIEW", "CODING_QUESTION_GENERATION", "GROQ", "qwen/qwen3.8-27b",
                () -> InterviewAiUsageContext.wrap(() -> {
                    InterviewAiUsageContext.Metadata inner = InterviewAiUsageContext.current();
                    assertNotNull(inner);
                    assertEquals(userId, inner.userId());
                    assertEquals("CODING_QUESTION_GENERATION", inner.operationName());
                })
        );
        assertNull(InterviewAiUsageContext.current());

        CompletableFuture.runAsync(wrapped).get();
        assertNull(InterviewAiUsageContext.current());
    }

    @Test
    void missingPricingAndOutboxRetryWorkSafely() {
        var unpriced = costCalculationService.calculateCost(
                "GROQ", "unknown-model", 500L, 100L, 0L, 0L, "PROVIDER_USAGE", Instant.now());
        assertEquals("UNPRICED", unpriced.calculationStatus());
        assertNull(unpriced.totalCost());

        InterviewAiUsageOutbox row = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("PRIMARY_QUESTION_GENERATION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(1000L)
                .outputTokens(250L)
                .cachedInputTokens(0L)
                .totalTokens(1250L)
                .totalCost(new BigDecimal("0.00035000"))
                .currency("USD")
                .pricingVersion("v1-2026-12")
                .calculationStatus("CALCULATED")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        when(outboxRepository.findPendingCalculation(any())).thenReturn(List.of());
        when(outboxRepository.findDuePending(any(), any())).thenReturn(List.of(row));

        doThrow(new RuntimeException("Down")).when(paymentClient).pushUsageBatch(anyList());
        assertEquals(0, outboxService.flushPendingUsage());
        assertEquals(1, row.getAttempts());

        reset(paymentClient);
        doNothing().when(paymentClient).pushUsageBatch(anyList());
        assertEquals(1, outboxService.flushPendingUsage());
        assertEquals(2, row.getAttempts());
        assertEquals("DELIVERED", row.getStatus());
        assertNotNull(row.getDeliveredAt());
    }

    @Test
    void pendingFailedAndMetadataUnavailableAreNeverDeliveredAndSingleRecordFlushesImmediately() {
        InterviewAiUsageOutbox pendingCalc = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-pending-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("PRIMARY_QUESTION_GENERATION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(100L)
                .outputTokens(50L)
                .totalTokens(150L)
                .calculationStatus("PENDING")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        InterviewAiUsageOutbox failedCall = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-fail-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("ANSWER_EVALUATION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(0L)
                .outputTokens(0L)
                .totalTokens(0L)
                .metadataSource("CALL_FAILED_NO_USAGE")
                .calculationStatus("PENDING")
                .callSucceeded(false)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();
        costCalculationService.calculateAndApply(failedCall);
        assertEquals("FAILED", failedCall.getCalculationStatus());

        InterviewAiUsageOutbox missingMeta = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-nometa-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("FOLLOW_UP_DECISION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(0L)
                .outputTokens(0L)
                .totalTokens(0L)
                .metadataSource("METADATA_UNAVAILABLE")
                .calculationStatus("PENDING")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();
        costCalculationService.calculateAndApply(missingMeta);
        assertEquals("METADATA_UNAVAILABLE", missingMeta.getCalculationStatus());

        InterviewAiUsageOutbox calculatedSingle = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-calc-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("PRIMARY_QUESTION_GENERATION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(1000L)
                .outputTokens(250L)
                .totalTokens(1250L)
                .totalCost(new BigDecimal("0.00035000"))
                .currency("USD")
                .pricingVersion("v1-2026-12")
                .calculationStatus("CALCULATED")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        when(outboxRepository.findPendingCalculation(any())).thenReturn(List.of());
        when(outboxRepository.findStuckProcessing(any(), any())).thenReturn(List.of());
        when(outboxRepository.findDuePending(any(), any()))
                .thenReturn(List.of(pendingCalc, failedCall, missingMeta, calculatedSingle));

        int delivered = outboxService.flushPendingUsage();
        assertEquals(1, delivered);
        assertEquals("DELIVERED", calculatedSingle.getStatus());
        assertEquals(1, calculatedSingle.getAttempts());
        assertEquals("PENDING", pendingCalc.getStatus());
        verify(paymentClient, times(1)).pushUsageBatch(argThat(list ->
                list.size() == 1 && calculatedSingle.getUsageId().equals(list.get(0).get("usageId"))));
    }

    @Test
    void restartRecoveryAndMissingTokenAreHandledSafely() {
        InterviewAiUsageOutbox stuckRow = InterviewAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("int-stuck-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("AI_INTERVIEW")
                .operationName("PRIMARY_QUESTION_GENERATION")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(100L)
                .outputTokens(50L)
                .totalTokens(150L)
                .totalCost(new BigDecimal("0.00005000"))
                .currency("USD")
                .pricingVersion("v1-2026-12")
                .calculationStatus("CALCULATED")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PROCESSING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(200))
                .build();

        when(outboxRepository.findStuckProcessing(any(), any())).thenReturn(List.of(stuckRow));
        assertEquals(1, outboxService.recoverStuckProcessing(Instant.now()));
        assertEquals("PENDING", stuckRow.getStatus());

        billingProperties.setInternalToken("");
        when(outboxRepository.findPendingCalculation(any())).thenReturn(List.of());
        when(outboxRepository.findStuckProcessing(any(), any())).thenReturn(List.of());
        assertEquals(0, outboxService.flushPendingUsage());
        verify(paymentClient, never()).pushUsageBatch(anyList());
    }

    private CallAdvisorChain mockChain(String model, int promptTokens, int completionTokens, long cachedTokens) {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(promptTokens);
        when(usage.getCompletionTokens()).thenReturn(completionTokens);
        when(usage.getCacheReadInputTokens()).thenReturn(cachedTokens);

        ChatResponseMetadata meta = mock(ChatResponseMetadata.class);
        when(meta.getModel()).thenReturn(model);
        when(meta.getUsage()).thenReturn(usage);

        ChatResponse chatResponse = mock(ChatResponse.class);
        when(chatResponse.getMetadata()).thenReturn(meta);

        ChatClientResponse clientResponse = new ChatClientResponse(chatResponse, Map.of());
        CallAdvisorChain chain = mock(CallAdvisorChain.class);
        when(chain.nextCall(any())).thenReturn(clientResponse);
        return chain;
    }
}
