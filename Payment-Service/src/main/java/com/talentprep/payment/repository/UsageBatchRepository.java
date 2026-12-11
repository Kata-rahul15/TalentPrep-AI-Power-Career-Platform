package com.talentprep.payment.repository;

import com.talentprep.payment.entity.UsageBatch;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsageBatchRepository extends JpaRepository<UsageBatch, UUID> {

    Optional<UsageBatch> findByBatchId(String batchId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM UsageBatch b WHERE b.id = :id")
    Optional<UsageBatch> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            SELECT b FROM UsageBatch b
            WHERE b.status IN ('SCHEDULED', 'RETRY_PENDING')
              AND b.nextAttemptAt <= :now
            ORDER BY b.scheduledAt ASC
            """)
    List<UsageBatch> findDueBatches(@Param("now") Instant now, Pageable pageable);

    @Query("""
            SELECT b FROM UsageBatch b
            WHERE b.status = 'PROCESSING'
              AND b.leaseUntil IS NOT NULL
              AND b.leaseUntil < :now
            ORDER BY b.leaseUntil ASC
            """)
    List<UsageBatch> findExpiredProcessingLeases(@Param("now") Instant now, Pageable pageable);

    long countByStatus(UsageBatchStatus status);

    List<UsageBatch> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
