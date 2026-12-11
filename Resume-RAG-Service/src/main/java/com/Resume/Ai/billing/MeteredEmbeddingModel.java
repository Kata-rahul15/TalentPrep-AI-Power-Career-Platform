package com.Resume.Ai.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * EmbeddingModel decorator capturing provider token usage metadata for embedding calls
 * (resume indexing, RAG similarity queries, and job-matching vector retrieval).
 */
public class MeteredEmbeddingModel implements EmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(MeteredEmbeddingModel.class);
    private static final String SERVICE_NAME = "RESUME_RAG_SERVICE";

    private final EmbeddingModel delegate;
    private final AiUsageOutboxService outboxService;
    private final String provider;
    private final String defaultModel;

    public MeteredEmbeddingModel(
            EmbeddingModel delegate,
            AiUsageOutboxService outboxService,
            String provider,
            String defaultModel) {
        this.delegate = delegate;
        this.outboxService = outboxService;
        this.provider = provider != null ? provider : "GOOGLE";
        this.defaultModel = defaultModel != null ? defaultModel : "gemini-embedding-001";
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        AiUsageContext.Metadata ctx = AiUsageContext.current();
        long startedNanos = System.nanoTime();
        String featureName = ctx != null && ctx.featureName() != null ? ctx.featureName() : "RESUME_EMBEDDING";
        String operationName = ctx != null && ctx.operationName() != null ? ctx.operationName() : "EMBED_TEXT";
        String requestId = ctx != null ? ctx.requestId() : null;

        try {
            EmbeddingResponse response = delegate.call(request);
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            recordEmbeddingUsage(ctx, featureName, operationName, requestId, response, durationMs, true);
            return response;
        } catch (RuntimeException ex) {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            if (ctx != null && ctx.userId() != null) {
                outboxService.recordUsage(
                        ctx.userId(), featureName, operationName, ctx.resumeId(),
                        requestId, provider, defaultModel,
                        0L, 0L, 0L, 0L, 0L, null, durationMs, "CALL_FAILED_NO_USAGE", false);
            }
            throw ex;
        }
    }

    @Override
    public float[] embed(Document document) {
        EmbeddingResponse response = call(new EmbeddingRequest(List.of(document.getText()), null));
        if (response == null || response.getResults() == null || response.getResults().isEmpty()) {
            return new float[0];
        }
        return response.getResult().getOutput();
    }

    private void recordEmbeddingUsage(
            AiUsageContext.Metadata ctx,
            String featureName,
            String operationName,
            String requestId,
            EmbeddingResponse response,
            long durationMs,
            boolean succeeded) {
        if (ctx == null || ctx.userId() == null) {
            return;
        }
        long inputTokens = 0L;
        long totalTokens = 0L;
        String model = defaultModel;
        String metadataSource = "METADATA_UNAVAILABLE";

        EmbeddingResponseMetadata meta = response != null ? response.getMetadata() : null;
        if (meta != null) {
            if (meta.getModel() != null && !meta.getModel().isBlank()) {
                model = meta.getModel();
            }
            Usage usage = meta.getUsage();
            if (usage != null) {
                Integer promptTokens = usage.getPromptTokens();
                Integer total = usage.getTotalTokens();
                if (promptTokens != null || total != null) {
                    metadataSource = "PROVIDER_USAGE";
                    inputTokens = promptTokens != null ? promptTokens.longValue() : total.longValue();
                    totalTokens = total != null ? total.longValue() : inputTokens;
                }
            }
        }

        String breakdown = String.format(
                "{\"inputTokens\":%d,\"outputTokens\":0,\"cachedInputTokens\":0,\"totalTokens\":%d,\"embeddingMetadataAvailable\":%s}",
                inputTokens, totalTokens, "PROVIDER_USAGE".equals(metadataSource));

        ResumeAiUsageOutbox saved = outboxService.recordUsage(
                ctx.userId(), featureName, operationName, ctx.resumeId(),
                requestId, provider, model,
                inputTokens, 0L, 0L, 0L, totalTokens, breakdown, durationMs, metadataSource, succeeded);

        String usageId = saved != null ? saved.getUsageId() : "unpersisted";
        log.info("[AI_USAGE_CAPTURE] response received requestId={} usageId={} service={} feature={} provider={} model={} inputTokens={} outputTokens=0 cachedInputTokens=0 durationMs={} succeeded={} metadataSource={}",
                requestId, usageId, SERVICE_NAME, featureName, provider, model, inputTokens, durationMs, succeeded, metadataSource);
    }
}
