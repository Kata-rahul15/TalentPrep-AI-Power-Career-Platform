package com.talentprep.interview.billing;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InterviewAiUsageOutboxRepository extends JpaRepository<InterviewAiUsageOutbox, UUID> {

    Optional<InterviewAiUsageOutbox> findByUsageId(String usageId);

    @Query("""
            SELECT u FROM InterviewAiUsageOutbox u
            WHERE u.status = 'PENDING'
              AND u.calculationStatus = 'CALCULATED'
              AND u.totalCost IS NOT NULL
              AND u.currency IS NOT NULL
              AND u.pricingVersion IS NOT NULL
              AND u.nextAttemptAt <= :now
            ORDER BY u.createdAt ASC
            """)
    List<InterviewAiUsageOutbox> findDuePending(@Param("now") Instant now, Pageable pageable);

    @Query("SELECT u FROM InterviewAiUsageOutbox u WHERE u.status = 'PROCESSING' AND u.nextAttemptAt <= :cutoff ORDER BY u.createdAt ASC")
    List<InterviewAiUsageOutbox> findStuckProcessing(@Param("cutoff") Instant cutoff, Pageable pageable);

    @Query("SELECT u FROM InterviewAiUsageOutbox u WHERE u.calculationStatus = 'PENDING' ORDER BY u.createdAt ASC")
    List<InterviewAiUsageOutbox> findPendingCalculation(Pageable pageable);

    @Query("SELECT u FROM InterviewAiUsageOutbox u WHERE u.calculationStatus = 'UNPRICED' AND (u.metadataSource IS NULL OR (u.metadataSource <> 'METADATA_UNAVAILABLE' AND u.metadataSource <> 'CALL_FAILED_NO_USAGE')) ORDER BY u.createdAt ASC")
    List<InterviewAiUsageOutbox> findReconcilableUnpriced(Pageable pageable);

    @Query("SELECT u FROM InterviewAiUsageOutbox u WHERE u.status = 'FAILED' AND u.calculationStatus = 'CALCULATED' AND u.totalCost IS NOT NULL ORDER BY u.createdAt ASC")
    List<InterviewAiUsageOutbox> findFailedRecords(Pageable pageable);

    long countByStatus(String status);

    long countByCalculationStatus(String calculationStatus);
}
