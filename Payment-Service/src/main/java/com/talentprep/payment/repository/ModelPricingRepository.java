package com.talentprep.payment.repository;

import com.talentprep.payment.entity.ModelPricing;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModelPricingRepository extends JpaRepository<ModelPricing, UUID> {

    @Query("""
            SELECT p FROM ModelPricing p
            WHERE UPPER(p.provider) = UPPER(:provider)
              AND LOWER(p.model) = LOWER(:model)
              AND p.active = TRUE
              AND p.effectiveFrom <= :timestamp
              AND (p.effectiveTo IS NULL OR p.effectiveTo > :timestamp)
            ORDER BY p.effectiveFrom DESC
            """)
    List<ModelPricing> findEffectivePricing(
            @Param("provider") String provider,
            @Param("model") String model,
            @Param("timestamp") Instant timestamp);

    Optional<ModelPricing> findByProviderAndModelAndPricingVersion(String provider, String model, String pricingVersion);

    List<ModelPricing> findAllByOrderByProviderAscModelAscEffectiveFromDesc();
}
