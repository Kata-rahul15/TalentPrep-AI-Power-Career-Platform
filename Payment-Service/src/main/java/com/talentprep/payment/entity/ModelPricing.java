package com.talentprep.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "model_pricing",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_model_pricing_provider_model_ver", columnNames = {"provider", "model", "pricing_version"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelPricing {

    @Id
    private UUID id;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "pricing_version", nullable = false, length = 50)
    private String pricingVersion;

    @Column(name = "input_rate_per_million", nullable = false, precision = 18, scale = 8)
    private BigDecimal inputRatePerMillion;

    @Column(name = "output_rate_per_million", nullable = false, precision = 18, scale = 8)
    private BigDecimal outputRatePerMillion;

    @Column(name = "cached_input_rate_per_million", nullable = false, precision = 18, scale = 8)
    @Builder.Default
    private BigDecimal cachedInputRatePerMillion = BigDecimal.ZERO;

    @Column(nullable = false, length = 10)
    @Builder.Default
    private String currency = "USD";

    @Column(name = "effective_from", nullable = false)
    private Instant effectiveFrom;

    @Column(name = "effective_to")
    private Instant effectiveTo;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }
}
