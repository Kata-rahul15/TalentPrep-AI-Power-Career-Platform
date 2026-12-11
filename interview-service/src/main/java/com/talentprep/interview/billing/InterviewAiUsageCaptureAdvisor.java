package com.talentprep.interview.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class InterviewAiUsageCaptureAdvisor implements CallAdvisor {

    private static final Logger log = LoggerFactory.getLogger(InterviewAiUsageCaptureAdvisor.class);
    private static final String SERVICE_NAME = "INTERVIEW_SERVICE";

    private final InterviewAiUsageOutboxService outboxService;

    public InterviewAiUsageCaptureAdvisor(InterviewAiUsageOutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Override
    public String getName() {
        return "TalentPrepInterviewAiUsageCaptureAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        InterviewAiUsageContext.Metadata ctx = InterviewAiUsageContext.current();
        long startedNanos = System.nanoTime();
        if (ctx != null) {
            log.info("[AI_USAGE_CAPTURE] invocation started requestId={} userId={} service={} feature={} operation={} provider={} model={} interviewId={}",
                    ctx.requestId(), ctx.userId(), SERVICE_NAME, ctx.featureName(), ctx.operationName(),
                    ctx.provider(), ctx.defaultModel(), ctx.interviewId());
        }
        try {
            ChatClientResponse response = chain.nextCall(request);
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            recordFromResponse(ctx, response, durationMs, true);
            return response;
        } catch (RuntimeException ex) {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            if (ctx != null) {
                log.warn("[AI_USAGE_CAPTURE] invocation failed requestId={} service={} feature={} operation={} provider={} model={} durationMs={} error={}",
                        ctx.requestId(), SERVICE_NAME, ctx.featureName(), ctx.operationName(),
                        ctx.provider(), ctx.defaultModel(), durationMs, ex.getClass().getSimpleName());
                outboxService.recordUsage(
                        ctx.userId(), ctx.sessionId(), ctx.interviewId(), ctx.answerId(),
                        ctx.questionId(), ctx.evaluationTaskId(), ctx.featureName(),
                        ctx.operationName(), ctx.requestId(), ctx.provider(), ctx.defaultModel(),
                        0L, 0L, 0L, 0L, 0L, null, durationMs, "CALL_FAILED_NO_USAGE", false);
            }
            throw ex;
        }
    }

    private void recordFromResponse(
            InterviewAiUsageContext.Metadata ctx,
            ChatClientResponse clientResponse,
            long durationMs,
            boolean succeeded) {
        if (ctx == null) return;
        long input = 0L;
        long output = 0L;
        long cached = 0L;
        long other = 0L;
        long total = 0L;
        String model = ctx.defaultModel();
        String metadataSource = "METADATA_UNAVAILABLE";
        String tokenBreakdown = null;

        ChatResponse chatResponse = clientResponse != null ? clientResponse.chatResponse() : null;
        ChatResponseMetadata meta = chatResponse != null ? chatResponse.getMetadata() : null;
        if (meta != null) {
            if (meta.getModel() != null && !meta.getModel().isBlank()) {
                model = meta.getModel();
            }
            Usage usage = meta.getUsage();
            if (usage != null) {
                boolean hasCounts = usage.getPromptTokens() != null
                        || usage.getCompletionTokens() != null
                        || usage.getTotalTokens() != null;
                if (hasCounts) {
                    metadataSource = "PROVIDER_USAGE";
                }
                if (usage.getPromptTokens() != null) input = usage.getPromptTokens().longValue();
                if (usage.getCompletionTokens() != null) output = usage.getCompletionTokens().longValue();
                if (usage.getCacheReadInputTokens() != null) cached = usage.getCacheReadInputTokens();
                if (usage.getCacheWriteInputTokens() != null && usage.getCacheWriteInputTokens() > 0) {
                    other += usage.getCacheWriteInputTokens();
                }
                if (usage.getTotalTokens() != null) {
                    total = usage.getTotalTokens().longValue();
                } else {
                    total = input + output + other;
                }
                tokenBreakdown = String.format(
                        "{\"inputTokens\":%d,\"outputTokens\":%d,\"cachedInputTokens\":%d,\"otherTokens\":%d,\"totalTokens\":%d}",
                        input, output, cached, other, total);
            }
        }

        InterviewAiUsageOutbox saved = outboxService.recordUsage(
                ctx.userId(), ctx.sessionId(), ctx.interviewId(), ctx.answerId(),
                ctx.questionId(), ctx.evaluationTaskId(), ctx.featureName(),
                ctx.operationName(), ctx.requestId(), ctx.provider(), model,
                input, output, cached, other, total, tokenBreakdown, durationMs, metadataSource, succeeded);

        String usageId = saved != null ? saved.getUsageId() : "unpersisted";
        log.info("[AI_USAGE_CAPTURE] response received requestId={} usageId={} service={} feature={} provider={} model={} inputTokens={} outputTokens={} cachedInputTokens={} durationMs={} succeeded={} metadataSource={}",
                ctx.requestId(), usageId, SERVICE_NAME, ctx.featureName(),
                ctx.provider(), model, input, output, cached, durationMs, succeeded, metadataSource);
    }
}
