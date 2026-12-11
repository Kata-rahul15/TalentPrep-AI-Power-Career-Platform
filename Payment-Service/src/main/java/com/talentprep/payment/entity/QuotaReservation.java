package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.QuotaReservationStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "quota_reservations",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_quota_res_user_feature_idemp", columnNames = {"user_id", "feature_key", "idempotency_key"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuotaReservation {

    @Id
    private UUID id;

    @Column(name = "quota_usage_id", nullable = false)
    private UUID quotaUsageId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "feature_key", nullable = false, length = 60)
    private FeatureKey featureKey;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "resource_reference_id", length = 150)
    private String resourceReferenceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private QuotaReservationStatus status;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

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
}
