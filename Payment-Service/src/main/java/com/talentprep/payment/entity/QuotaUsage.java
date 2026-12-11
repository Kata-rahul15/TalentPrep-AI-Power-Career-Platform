package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.PlanCode;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "quota_usage",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_quota_usage_user_feature_period", columnNames = {"user_id", "feature_key", "period_start"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuotaUsage {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "feature_key", nullable = false, length = 60)
    private FeatureKey featureKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan_code", nullable = false, length = 50)
    private PlanCode planCode;

    @Column(name = "period_start", nullable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false)
    private Instant periodEnd;

    @Column(name = "limit_count", nullable = false)
    private Integer limitCount;

    @Column(name = "reserved_count", nullable = false)
    @Builder.Default
    private Integer reservedCount = 0;

    @Column(name = "consumed_count", nullable = false)
    @Builder.Default
    private Integer consumedCount = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public int totalCommitted() {
        return reservedCount + consumedCount;
    }

    public int remaining() {
        return Math.max(0, limitCount - totalCommitted());
    }
}
