package com.talentprep.payment.entity.enums;

public enum WebhookProcessingStatus {
    RECEIVED,
    PROCESSING,
    PROCESSED,
    DUPLICATE,
    RETRY_SCHEDULED,
    FAILED,
    IGNORED
}
