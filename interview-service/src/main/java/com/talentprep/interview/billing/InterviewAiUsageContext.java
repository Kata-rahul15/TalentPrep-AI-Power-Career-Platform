package com.talentprep.interview.billing;

import java.util.UUID;
import java.util.function.Supplier;

public final class InterviewAiUsageContext {

    public record Metadata(
            UUID userId,
            UUID sessionId,
            UUID interviewId,
            UUID answerId,
            UUID questionId,
            UUID evaluationTaskId,
            String featureName,
            String operationName,
            String requestId,
            String provider,
            String defaultModel
    ) {
        public Metadata(
                UUID userId,
                UUID sessionId,
                String operationName,
                String requestId,
                String provider,
                String defaultModel) {
            this(userId, sessionId, sessionId, null, null, null,
                    "AI_INTERVIEW", operationName, requestId, provider, defaultModel);
        }
    }

    private static final ThreadLocal<Metadata> HOLDER = new ThreadLocal<>();

    private InterviewAiUsageContext() {}

    public static Metadata current() {
        return HOLDER.get();
    }

    public static Metadata capture() {
        return HOLDER.get();
    }

    public static void restore(Metadata metadata) {
        if (metadata == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(metadata);
        }
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static <T> T supplyWith(
            UUID userId,
            UUID sessionId,
            String operationName,
            String provider,
            String defaultModel,
            Supplier<T> supplier) {
        return supplyWith(
                userId, sessionId, null, null, null,
                "AI_INTERVIEW", operationName, provider, defaultModel, supplier);
    }

    public static <T> T supplyWith(
            UUID userId,
            UUID interviewId,
            UUID answerId,
            UUID questionId,
            UUID evaluationTaskId,
            String featureName,
            String operationName,
            String provider,
            String defaultModel,
            Supplier<T> supplier) {
        Metadata previous = HOLDER.get();
        String requestId = previous != null && previous.requestId() != null
                ? previous.requestId()
                : UUID.randomUUID().toString();
        HOLDER.set(new Metadata(
                userId,
                interviewId,
                interviewId,
                answerId,
                questionId,
                evaluationTaskId,
                featureName != null ? featureName : "AI_INTERVIEW",
                operationName,
                requestId,
                provider,
                defaultModel));
        try {
            return supplier.get();
        } finally {
            restore(previous);
        }
    }

    public static <T> T withOperation(String operationName, Supplier<T> supplier) {
        Metadata current = HOLDER.get();
        if (current == null) {
            return supplier.get();
        }
        HOLDER.set(new Metadata(
                current.userId(),
                current.sessionId(),
                current.interviewId(),
                current.answerId(),
                current.questionId(),
                current.evaluationTaskId(),
                current.featureName(),
                operationName,
                current.requestId(),
                current.provider(),
                current.defaultModel()));
        try {
            return supplier.get();
        } finally {
            restore(current);
        }
    }

    public static Runnable wrap(Runnable runnable) {
        Metadata captured = HOLDER.get();
        return () -> {
            Metadata previous = HOLDER.get();
            restore(captured);
            try {
                runnable.run();
            } finally {
                restore(previous);
            }
        };
    }
}
