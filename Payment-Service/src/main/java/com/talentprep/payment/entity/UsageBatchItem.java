package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.UsageBatchItemStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "usage_batch_items",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_usage_batch_items_usage_id", columnNames = {"usage_id"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UsageBatchItem {

    @Id
    private UUID id;

    @Column(name = "batch_id", nullable = false, length = 100)
    private String batchId;

    @Column(name = "usage_id", nullable = false, unique = true, length = 150)
    private String usageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 30)
    @Builder.Default
    private UsageBatchItemStatus processingStatus = UsageBatchItemStatus.PENDING;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }
}
