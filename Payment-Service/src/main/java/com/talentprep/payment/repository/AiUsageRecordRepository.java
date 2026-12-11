package com.talentprep.payment.repository;

import com.talentprep.payment.entity.AiUsageRecord;
import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiUsageRecordRepository extends JpaRepository<AiUsageRecord, UUID>, JpaSpecificationExecutor<AiUsageRecord> {

    Optional<AiUsageRecord> findByUsageId(String usageId);

    boolean existsByUsageId(String usageId);

    Page<AiUsageRecord> findAllByUserIdOrderByUsageTimestampDesc(UUID userId, Pageable pageable);

    List<AiUsageRecord> findAllByUserIdAndUsageTimestampBetween(UUID userId, Instant from, Instant to);

    List<AiUsageRecord> findTop100ByCostStatusInOrderByCreatedAtAsc(List<CostStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM AiUsageRecord a
            WHERE a.batchId IS NULL
              AND a.batchStatus IN ('RECEIVED', 'PENDING')
            ORDER BY a.createdAt ASC
            """)
    List<AiUsageRecord> findUnbatchedForUpdate(Pageable pageable);

    List<AiUsageRecord> findAllByUsageIdIn(List<String> usageIds);

    long countByBatchStatus(UsageBatchStatus status);

    long countByLedgerPostedFalse();

    List<AiUsageRecord> findAllByUsageTimestampBetween(Instant from, Instant to);

    long countByCostStatusIn(List<CostStatus> statuses);

    @Query("SELECT COALESCE(SUM(a.inputTokens), 0) FROM AiUsageRecord a WHERE a.userId = :userId AND a.usageTimestamp >= :from")
    long sumInputTokensForUserSince(@Param("userId") UUID userId, @Param("from") Instant from);

    @Query("SELECT COALESCE(SUM(a.outputTokens), 0) FROM AiUsageRecord a WHERE a.userId = :userId AND a.usageTimestamp >= :from")
    long sumOutputTokensForUserSince(@Param("userId") UUID userId, @Param("from") Instant from);

    @Query("SELECT COALESCE(SUM(a.costAmount), 0) FROM AiUsageRecord a WHERE a.costAmount IS NOT NULL")
    BigDecimal sumTotalCostAmount();

    @Query("""
            SELECT a.sourceService, COUNT(a), COALESCE(SUM(a.inputTokens), 0), COALESCE(SUM(a.outputTokens), 0), COALESCE(SUM(a.costAmount), 0)
            FROM AiUsageRecord a
            GROUP BY a.sourceService
            """)
    List<Object[]> summarizeBySourceService();

    @Query("""
            SELECT a.provider, a.model, COUNT(a), COALESCE(SUM(a.inputTokens), 0), COALESCE(SUM(a.outputTokens), 0), COALESCE(SUM(a.costAmount), 0)
            FROM AiUsageRecord a
            GROUP BY a.provider, a.model
            """)
    List<Object[]> summarizeByProviderAndModel();

    @Query("""
            SELECT a.featureName, COUNT(a), COALESCE(SUM(a.inputTokens), 0), COALESCE(SUM(a.outputTokens), 0), COALESCE(SUM(a.costAmount), 0)
            FROM AiUsageRecord a
            GROUP BY a.featureName
            """)
    List<Object[]> summarizeByFeature();

    @Query("""
            SELECT a.userId, COUNT(a), COALESCE(SUM(a.inputTokens), 0), COALESCE(SUM(a.outputTokens), 0), COALESCE(SUM(a.costAmount), 0)
            FROM AiUsageRecord a
            GROUP BY a.userId
            ORDER BY COALESCE(SUM(a.costAmount), 0) DESC
            """)
    List<Object[]> summarizeByUser(Pageable pageable);

    @Query("SELECT COALESCE(SUM(a.inputTokens), 0) FROM AiUsageRecord a")
    long sumTotalInputTokens();

    @Query("SELECT COALESCE(SUM(a.outputTokens), 0) FROM AiUsageRecord a")
    long sumTotalOutputTokens();

    @Query("SELECT COUNT(a), COALESCE(SUM(a.inputTokens), 0), COALESCE(SUM(a.outputTokens), 0), COALESCE(SUM(a.costAmount), 0) FROM AiUsageRecord a WHERE a.userId = :userId")
    List<Object[]> summarizeTotalsForUser(@Param("userId") UUID userId);

    List<AiUsageRecord> findAllByUsageTimestampBetweenOrderByUsageTimestampAsc(Instant from, Instant to);
}
