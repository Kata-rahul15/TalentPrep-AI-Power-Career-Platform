package com.talentprep.payment.repository;

import com.talentprep.payment.entity.OutboxEvent;
import com.talentprep.payment.entity.enums.OutboxStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT o FROM OutboxEvent o
            WHERE o.status = 'PENDING' AND o.nextAttemptAt <= :now
            ORDER BY o.createdAt ASC
            """)
    List<OutboxEvent> findDuePendingEvents(@Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT o FROM OutboxEvent o
            WHERE o.status = 'PROCESSING' AND o.nextAttemptAt <= :cutoff
            ORDER BY o.createdAt ASC
            """)
    List<OutboxEvent> findStuckProcessingEvents(@Param("cutoff") Instant cutoff, Pageable pageable);

    long countByStatus(OutboxStatus status);

    boolean existsByEventId(String eventId);

    List<OutboxEvent> findTop50ByStatusOrderByCreatedAtDesc(OutboxStatus status);
}
