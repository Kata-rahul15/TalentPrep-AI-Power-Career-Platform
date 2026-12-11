package com.talentprep.payment.entity.enums;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum PaymentStatus {
    CREATED,
    PENDING,
    PROCESSING,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(PaymentStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(CREATED, EnumSet.of(CREATED, PENDING, PROCESSING, SUCCEEDED, FAILED, CANCELLED));
        ALLOWED_TRANSITIONS.put(PENDING, EnumSet.of(PENDING, PROCESSING, SUCCEEDED, FAILED, CANCELLED));
        ALLOWED_TRANSITIONS.put(PROCESSING, EnumSet.of(PROCESSING, SUCCEEDED, FAILED));
        // Terminal states: never downgrade SUCCEEDED to FAILED/CANCELLED from late/out-of-order webhooks.
        ALLOWED_TRANSITIONS.put(SUCCEEDED, EnumSet.of(SUCCEEDED));
        ALLOWED_TRANSITIONS.put(FAILED, EnumSet.of(FAILED, SUCCEEDED));
        // Allow delayed captured webhook or provider reconciliation to upgrade an abandoned/cancelled order to SUCCEEDED.
        ALLOWED_TRANSITIONS.put(CANCELLED, EnumSet.of(CANCELLED, SUCCEEDED));
    }

    public boolean canTransitionTo(PaymentStatus target) {
        return target != null && ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    public boolean isTerminal() {
        return this == SUCCEEDED;
    }
}
