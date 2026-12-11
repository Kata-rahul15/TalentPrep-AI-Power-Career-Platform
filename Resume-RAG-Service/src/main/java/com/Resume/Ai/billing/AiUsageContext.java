package com.Resume.Ai.billing;

import java.util.UUID;
import java.util.function.Supplier;

public final class AiUsageContext {

    public record Metadata(
            UUID userId,
            String featureName,
            String operationName,
            UUID resumeId,
            String requestId,
            String provider,
            String defaultModel
    ) {}

    private static final ThreadLocal<Metadata> HOLDER = new ThreadLocal<>();

    private AiUsageContext() {}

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
            String featureName,
            String operationName,
            UUID resumeId,
            String provider,
            String defaultModel,
            Supplier<T> supplier) {
        Metadata previous = HOLDER.get();
        String requestId = previous != null && previous.requestId() != null
                ? previous.requestId()
                : UUID.randomUUID().toString();
        HOLDER.set(new Metadata(
                userId,
                featureName,
                operationName,
                resumeId,
                requestId,
                provider,
                defaultModel));
        try {
            return supplier.get();
        } finally {
            restore(previous);
        }
    }

    public static void runWith(
            UUID userId,
            String featureName,
            String operationName,
            UUID resumeId,
            String provider,
            String defaultModel,
            Runnable runnable) {
        supplyWith(userId, featureName, operationName, resumeId, provider, defaultModel, () -> {
            runnable.run();
            return null;
        });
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
