package com.talentprep.payment.repository;

import com.talentprep.payment.entity.QuotaUsage;
import com.talentprep.payment.entity.enums.FeatureKey;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuotaUsageRepository extends JpaRepository<QuotaUsage, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM QuotaUsage q WHERE q.id = :id")
    Optional<QuotaUsage> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM QuotaUsage q WHERE q.userId = :userId AND q.featureKey = :featureKey AND q.periodStart <= :now AND q.periodEnd > :now ORDER BY q.periodStart DESC")
    List<QuotaUsage> findActiveForUpdate(
            @Param("userId") UUID userId,
            @Param("featureKey") FeatureKey featureKey,
            @Param("now") Instant now);

    Optional<QuotaUsage> findFirstByUserIdAndFeatureKeyAndPeriodEndAfterOrderByPeriodStartDesc(
            UUID userId, FeatureKey featureKey, Instant now);

    List<QuotaUsage> findAllByUserIdAndPeriodEndAfter(UUID userId, Instant now);

    @Query("SELECT q FROM QuotaUsage q WHERE q.periodEnd > :now AND (q.reservedCount + q.consumedCount) >= q.limitCount AND q.limitCount > 0")
    List<QuotaUsage> findExceedingActiveQuotas(@Param("now") Instant now);
}
