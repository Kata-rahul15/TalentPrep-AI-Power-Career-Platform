package com.Resume.Ai.billing;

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
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResumeBillingAndUsageTest {

    private ResumeAiUsageOutboxRepository outboxRepository;
    private PaymentBillingClient billingClient;
    private ResumeBillingProperties billingProperties;
    private AiPricingProperties pricingProperties;
    private AiCostCalculationService costCalculationService;
    private AiUsageOutboxService outboxService;

    @BeforeEach
    void setUp() {
        Map<UUID, ResumeAiUsageOutbox> store = new java.util.concurrent.ConcurrentHashMap<>();
        outboxRepository = mock(ResumeAiUsageOutboxRepository.class);
        when(outboxRepository.save(any(ResumeAiUsageOutbox.class))).thenAnswer(inv -> {
            ResumeAiUsageOutbox row = inv.getArgument(0);
            if (row.getId() == null) row.setId(UUID.randomUUID());
            store.put(row.getId(), row);
            return row;
        });
        when(outboxRepository.findById(any(UUID.class))).thenAnswer(inv ->
                java.util.Optional.ofNullable(store.get(inv.getArgument(0))));
        billingClient = mock(PaymentBillingClient.class);

        billingProperties = new ResumeBillingProperties();
        billingProperties.setInternalToken("test-token");
        billingProperties.setUsageReportingEnabled(true);
        billingProperties.setCostCalculationAsyncEnabled(false);

        pricingProperties = new AiPricingProperties();
        AiPricingProperties.ModelRate qwen = new AiPricingProperties.ModelRate();
        qwen.setProvider("GROQ");
        qwen.setModel("qwen/qwen3.8-27b");
        qwen.setInputRatePerMillion(new BigDecimal("0.20000000"));
        qwen.setOutputRatePerMillion(new BigDecimal("0.60000000"));
        qwen.setCachedInputRatePerMillion(new BigDecimal("0.05000000"));
        qwen.setCurrency("USD");
        qwen.setPricingVersion("v1-2026-12");
        qwen.setEffectiveDate(Instant.parse("2026-01-01T00:00:00Z"));

        AiPricingProperties.ModelRate gptOss = new AiPricingProperties.ModelRate();
        gptOss.setProvider("GROQ");
        gptOss.setModel("openai/gpt-oss-120b");
        gptOss.setInputRatePerMillion(new BigDecimal("0.15000000"));
        gptOss.setOutputRatePerMillion(new BigDecimal("0.60000000"));
        gptOss.setCachedInputRatePerMillion(BigDecimal.ZERO);
        gptOss.setCurrency("USD");
        gptOss.setPricingVersion("v1-2026-12");
        gptOss.setEffectiveDate(Instant.parse("2026-01-01T00:00:00Z"));

        AiPricingProperties.ModelRate geminiEmbed = new AiPricingProperties.ModelRate();
        geminiEmbed.setProvider("GOOGLE");
        geminiEmbed.setModel("gemini-embedding-001");
        geminiEmbed.setInputRatePerMillion(new BigDecimal("0.02500000"));
        geminiEmbed.setOutputRatePerMillion(BigDecimal.ZERO);
        geminiEmbed.setCurrency("USD");
        geminiEmbed.setPricingVersion("v1-2026-12");
        geminiEmbed.setEffectiveDate(Instant.parse("2026-01-01T00:00:00Z"));

        pricingProperties.setModels(List.of(qwen, gptOss, geminiEmbed));
        costCalculationService = new AiCostCalculationService(pricingProperties, outboxRepository, billingProperties);
        outboxService = new AiUsageOutboxService(outboxRepository, billingClient, billingProperties);
        outboxService.setCostCalculationService(costCalculationService);
    }

    @AfterEach
    void cleanContext() {
        AiUsageContext.clear();
    }

    @Test
    void advisorCapturesAndCalculatesResumeAnalysisAndAtsUsage() {
        AiUsageCaptureAdvisor advisor = new AiUsageCaptureAdvisor(outboxService);
        CallAdvisorChain chain = mockChain("openai/gpt-oss-120b", 2000, 500, 0L);

        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        AiUsageContext.supplyWith(
                userId, "RESUME_ANALYSIS", "ANALYZE_AND_ATS", resumeId, "GROQ", "openai/gpt-oss-120b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("analyze"), Map.of()), chain)
        );

        var captor = org.mockito.ArgumentCaptor.forClass(ResumeAiUsageOutbox.class);
        verify(outboxRepository, atLeastOnce()).save(captor.capture());
        ResumeAiUsageOutbox saved = captor.getValue();
        assertEquals("RESUME_ANALYSIS", saved.getFeatureName());
        assertEquals("ANALYZE_AND_ATS", saved.getOperationName());
        assertEquals("PROVIDER_USAGE", saved.getMetadataSource());
        assertEquals(2000L, saved.getInputTokens());
        assertEquals(500L, saved.getOutputTokens());
        assertEquals("CALCULATED", saved.getCalculationStatus());
        // (2000/1M)*0.15 + (500/1M)*0.60 = 0.0003 + 0.0003 = 0.00060000
        assertEquals(0, new BigDecimal("0.00060000").compareTo(saved.getTotalCost()));
    }

    @Test
    void advisorCapturesRagCareerAgentAndJobMatchingFeatures() {
        AiUsageCaptureAdvisor advisor = new AiUsageCaptureAdvisor(outboxService);
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        // RAG
        CallAdvisorChain ragChain = mockChain("qwen/qwen3.8-27b", 1000, 200, 400L);
        AiUsageContext.supplyWith(userId, "RESUME_RAG", "RAG_QA", resumeId, "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("rag"), Map.of()), ragChain));

        // Career Agent
        CallAdvisorChain agentChain = mockChain("qwen/qwen3.8-27b", 1200, 300, 0L);
        AiUsageContext.supplyWith(userId, "AI_CAREER_AGENT", "CAREER_AGENT_CHAT", resumeId, "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("agent"), Map.of()), agentChain));

        // Job Matching
        CallAdvisorChain matchChain = mockChain("qwen/qwen3.8-27b", 800, 150, 0L);
        AiUsageContext.supplyWith(userId, "JOB_MATCHING", "EVALUATE_MATCH", resumeId, "GROQ", "qwen/qwen3.8-27b",
                () -> advisor.adviseCall(new ChatClientRequest(new Prompt("match"), Map.of()), matchChain));

        var captor = org.mockito.ArgumentCaptor.forClass(ResumeAiUsageOutbox.class);
        verify(outboxRepository, atLeast(3)).save(captor.capture());
        List<ResumeAiUsageOutbox> entries = captor.getAllValues();
        assertTrue(entries.stream().anyMatch(e -> "RESUME_RAG".equals(e.getFeatureName())));
        assertTrue(entries.stream().anyMatch(e -> "AI_CAREER_AGENT".equals(e.getFeatureName())));
        assertTrue(entries.stream().anyMatch(e -> "JOB_MATCHING".equals(e.getFeatureName())));

        // Verify cached tokens are NOT double counted on RAG record:
        // uncached = 1000 - 400 = 600 -> 600/1M*0.20 = 0.00012; cached = 400/1M*0.05 = 0.00002; output = 200/1M*0.60 = 0.00012; total = 0.00026
        ResumeAiUsageOutbox ragRow = entries.stream().filter(e -> "RESUME_RAG".equals(e.getFeatureName())).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("0.00026000").compareTo(ragRow.getTotalCost()));
    }

    @Test
    void meteredEmbeddingModelCapturesUsageAndHandlesMissingMetadata() {
        EmbeddingModel delegate = mock(EmbeddingModel.class);
        MeteredEmbeddingModel metered = new MeteredEmbeddingModel(delegate, outboxService, "GOOGLE", "gemini-embedding-001");

        Usage embedUsage = mock(Usage.class);
        when(embedUsage.getPromptTokens()).thenReturn(400);
        when(embedUsage.getTotalTokens()).thenReturn(400);
        EmbeddingResponseMetadata metaWithUsage = new EmbeddingResponseMetadata("gemini-embedding-001", embedUsage);
        EmbeddingResponse okResp = new EmbeddingResponse(List.of(), metaWithUsage);
        when(delegate.call(any())).thenReturn(okResp);

        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        AiUsageContext.supplyWith(userId, "RESUME_EMBEDDING", "INDEX_RESUME_CHUNKS", resumeId, "GOOGLE", "gemini-embedding-001",
                () -> metered.call(new EmbeddingRequest(List.of("chunk text"), null)));

        var captor = org.mockito.ArgumentCaptor.forClass(ResumeAiUsageOutbox.class);
        verify(outboxRepository, atLeastOnce()).save(captor.capture());
        ResumeAiUsageOutbox embedSaved = captor.getValue();
        assertEquals("PROVIDER_USAGE", embedSaved.getMetadataSource());
        assertEquals("CALCULATED", embedSaved.getCalculationStatus());
        assertEquals(400L, embedSaved.getInputTokens());
        assertEquals(0, new BigDecimal("0.00001000").compareTo(embedSaved.getTotalCost()));

        // Missing metadata case -> explicit METADATA_UNAVAILABLE + UNPRICED (never fabricated)
        EmbeddingResponse noUsageResp = new EmbeddingResponse(List.of(), new EmbeddingResponseMetadata("gemini-embedding-001", null));
        when(delegate.call(any())).thenReturn(noUsageResp);
        AiUsageContext.supplyWith(userId, "RESUME_RAG", "EMBED_SEARCH_QUERY", resumeId, "GOOGLE", "gemini-embedding-001",
                () -> metered.call(new EmbeddingRequest(List.of("query"), null)));

        verify(outboxRepository, atLeast(2)).save(captor.capture());
        ResumeAiUsageOutbox unavailable = captor.getValue();
        assertEquals("METADATA_UNAVAILABLE", unavailable.getMetadataSource());
        assertEquals("METADATA_UNAVAILABLE", unavailable.getCalculationStatus());
        assertNull(unavailable.getTotalCost());
    }

    @Test
    void missingPricingMarksUnpricedWithoutFabricatingValues() {
        var result = costCalculationService.calculateCost(
                "GROQ", "non-existent-model", 1000L, 200L, 0L, 0L, "PROVIDER_USAGE", Instant.now());
        assertEquals("UNPRICED", result.calculationStatus());
        assertNull(result.inputCost());
        assertNull(result.outputCost());
        assertNull(result.totalCost());
        assertNull(result.pricingVersion());
    }

    @Test
    void outboxDeliversAndRetriesWithExponentialBackoffWithoutDeleting() {
        ResumeAiUsageOutbox row = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_RAG")
                .operationName("RAG_QA")
                .provider("GROQ")
                .model("qwen/qwen3.8-27b")
                .inputTokens(100L)
                .outputTokens(50L)
                .cachedInputTokens(0L)
                .totalTokens(150L)
                .totalCost(new BigDecimal("0.00005000"))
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

        doThrow(new RuntimeException("Payment-Service unavailable")).when(billingClient).pushUsageBatch(anyList());
        int failedPass = outboxService.flushPendingUsage();
        assertEquals(0, failedPass);
        assertEquals(1, row.getAttempts());
        assertEquals("PENDING", row.getStatus());
        assertNotNull(row.getNextAttemptAt());

        reset(billingClient);
        doNothing().when(billingClient).pushUsageBatch(anyList());
        int okPass = outboxService.flushPendingUsage();
        assertEquals(1, okPass);
        assertEquals(2, row.getAttempts());
        assertEquals("DELIVERED", row.getStatus());
        assertNotNull(row.getDeliveredAt());
        verify(outboxRepository, never()).delete(any());
    }

    @Test
    void pendingAndFailedCalculationsAreNeverDeliveredAndSingleRecordBatchFlushesImmediately() {
        ResumeAiUsageOutbox pendingCalc = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-pending-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_ANALYSIS")
                .operationName("ANALYZE_AND_ATS")
                .provider("GROQ")
                .model("openai/gpt-oss-120b")
                .inputTokens(100L)
                .outputTokens(50L)
                .cachedInputTokens(0L)
                .totalTokens(150L)
                .calculationStatus("PENDING")
                .callSucceeded(true)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        ResumeAiUsageOutbox failedCalc = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-failed-call-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_ANALYSIS")
                .operationName("ANALYZE_AND_ATS")
                .provider("GROQ")
                .model("openai/gpt-oss-120b")
                .inputTokens(0L)
                .outputTokens(0L)
                .cachedInputTokens(0L)
                .totalTokens(0L)
                .metadataSource("CALL_FAILED_NO_USAGE")
                .calculationStatus("PENDING")
                .callSucceeded(false)
                .usageTimestamp(Instant.now())
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        costCalculationService.calculateAndApply(failedCalc);
        assertEquals("FAILED", failedCalc.getCalculationStatus());
        assertNull(failedCalc.getTotalCost());

        ResumeAiUsageOutbox calculatedSingle = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-calc-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_ANALYSIS")
                .operationName("ANALYZE_AND_ATS")
                .provider("GROQ")
                .model("openai/gpt-oss-120b")
                .inputTokens(1000L)
                .outputTokens(200L)
                .cachedInputTokens(0L)
                .totalTokens(1200L)
                .totalCost(new BigDecimal("0.00027000"))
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
                .thenReturn(List.of(pendingCalc, failedCalc, calculatedSingle));

        int delivered = outboxService.flushPendingUsage();
        assertEquals(1, delivered);
        assertEquals("PENDING", pendingCalc.getStatus());
        assertEquals("PENDING", failedCalc.getStatus());
        assertEquals("DELIVERED", calculatedSingle.getStatus());
        assertEquals(1, calculatedSingle.getAttempts());
        verify(billingClient, times(1)).pushUsageBatch(argThat(list ->
                list.size() == 1 && calculatedSingle.getUsageId().equals(list.get(0).get("usageId"))));
    }

    @Test
    void restartRecoveryAndMissingTokenAreHandledSafely() {
        ResumeAiUsageOutbox stuckRow = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-stuck-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_RAG")
                .operationName("RAG_QA")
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
        int recovered = outboxService.recoverStuckProcessing(Instant.now());
        assertEquals(1, recovered);
        assertEquals("PENDING", stuckRow.getStatus());

        // Missing token skips delivery without marking DELIVERED
        billingProperties.setInternalToken("");
        when(outboxRepository.findPendingCalculation(any())).thenReturn(List.of());
        when(outboxRepository.findStuckProcessing(any(), any())).thenReturn(List.of());
        assertEquals(0, outboxService.flushPendingUsage());
        verify(billingClient, never()).pushUsageBatch(anyList());
    }

    @Test
    void startupRecoveryReconcilesAndFlushesWithoutOverlappingScheduledFlush() throws Exception {
        ResumeAiUsageOutbox dueRow = ResumeAiUsageOutbox.builder()
                .id(UUID.randomUUID())
                .usageId("res-startup-" + UUID.randomUUID())
                .sourceService("RESUME_RAG_SERVICE")
                .userId(UUID.randomUUID())
                .featureName("RESUME_RAG")
                .operationName("RAG_QA")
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
                .status("PENDING")
                .attempts(0)
                .nextAttemptAt(Instant.now().minusSeconds(1))
                .build();

        when(outboxRepository.findPendingCalculation(any())).thenReturn(List.of());
        when(outboxRepository.findStuckProcessing(any(), any())).thenReturn(List.of());
        when(outboxRepository.findFailedRecords(any())).thenReturn(List.of());
        when(outboxRepository.findDuePending(any(), any())).thenReturn(List.of(dueRow));

        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(inv -> {
            started.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return null;
        }).when(billingClient).pushUsageBatch(anyList());

        Thread recoveryThread = new Thread(() -> outboxService.recoverOnStartup());
        recoveryThread.start();
        assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));

        // While startup recovery holds flushLock, scheduled flush skips cleanly without duplicate push.
        assertEquals(0, outboxService.flushPendingUsage());

        release.countDown();
        recoveryThread.join(5000);

        verify(billingClient, times(1)).pushUsageBatch(anyList());
        assertEquals("DELIVERED", dueRow.getStatus());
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
