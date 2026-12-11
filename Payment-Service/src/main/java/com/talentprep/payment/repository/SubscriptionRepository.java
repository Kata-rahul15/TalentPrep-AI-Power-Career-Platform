package com.talentprep.payment.repository;

import com.talentprep.payment.entity.Subscription;
import com.talentprep.payment.entity.enums.SubscriptionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    Optional<Subscription> findByPaymentOrderId(UUID paymentOrderId);

    Optional<Subscription> findFirstByUserIdAndStatusOrderByCurrentPeriodEndDesc(UUID userId, SubscriptionStatus status);

    List<Subscription> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    Page<Subscription> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Subscription s WHERE s.userId = :userId AND s.status = 'ACTIVE' ORDER BY s.currentPeriodEnd DESC")
    List<Subscription> findActiveByUserIdForUpdate(@Param("userId") UUID userId);

    List<Subscription> findTop100ByStatusAndCurrentPeriodEndBefore(SubscriptionStatus status, Instant now);

    long countByStatus(SubscriptionStatus status);

    @Query("""
            SELECT s FROM Subscription s
            WHERE (:status IS NULL OR s.status = :status)
              AND (:planCode IS NULL OR s.planCode = :planCode)
              AND (:source IS NULL OR s.source = :source)
              AND (:userId IS NULL OR s.userId = :userId)
            ORDER BY s.createdAt DESC
            """)
    Page<Subscription> searchAdminSubscriptions(
            @Param("status") SubscriptionStatus status,
            @Param("planCode") com.talentprep.payment.entity.enums.PlanCode planCode,
            @Param("source") com.talentprep.payment.entity.enums.SubscriptionSource source,
            @Param("userId") UUID userId,
            Pageable pageable);
}
