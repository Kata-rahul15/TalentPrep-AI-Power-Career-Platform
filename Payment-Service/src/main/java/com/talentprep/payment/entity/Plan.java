package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.PlanCode;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "plans")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Plan {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan_code", nullable = false, unique = true, length = 50)
    private PlanCode planCode;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "amount_minor", nullable = false)
    private Long amountMinor;

    @Column(nullable = false, length = 10)
    private String currency;

    @Column(name = "billing_interval", nullable = false, length = 30)
    private String billingInterval;

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays;

    @Column(name = "feature_limits", nullable = false, columnDefinition = "TEXT")
    private String featureLimits;

    @Column(nullable = false)
    private boolean active;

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
