package com.talentprep.payment.repository;

import com.talentprep.payment.entity.PaymentTransaction;
import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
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

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction> findByProviderAndProviderPaymentId(PaymentProvider provider, String providerPaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PaymentTransaction t WHERE t.id = :id")
    Optional<PaymentTransaction> findByIdForUpdate(@Param("id") UUID id);

    Optional<PaymentTransaction> findFirstByPaymentOrderIdOrderByCreatedAtDesc(UUID paymentOrderId);

    Page<PaymentTransaction> findAllByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<PaymentTransaction> findAllByUserIdAndStatusOrderByCreatedAtDesc(
            UUID userId, PaymentStatus status, Pageable pageable);

    Page<PaymentTransaction> findAllByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(
            UUID userId, Instant from, Instant to, Pageable pageable);

    Page<PaymentTransaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<PaymentTransaction> findAllByPaymentModeOrderByCreatedAtDesc(PaymentMode paymentMode, Pageable pageable);

    Page<PaymentTransaction> findAllByStatusOrderByCreatedAtDesc(PaymentStatus status, Pageable pageable);

    List<PaymentTransaction> findAllByPaymentOrderId(UUID paymentOrderId);

    @Query("SELECT COALESCE(SUM(t.amountMinor), 0) FROM PaymentTransaction t WHERE t.paymentMode = :mode AND t.status = :status")
    long sumAmountMinorByModeAndStatus(@Param("mode") PaymentMode mode, @Param("status") PaymentStatus status);

    @Query("SELECT COALESCE(SUM(t.refundedAmountMinor), 0) FROM PaymentTransaction t WHERE t.paymentMode = :mode AND t.refundStatus = 'REFUNDED'")
    long sumRefundedMinorByMode(@Param("mode") PaymentMode mode);

    long countByStatus(PaymentStatus status);

    @Query("""
            SELECT t FROM PaymentTransaction t
            WHERE (:mode IS NULL OR t.paymentMode = :mode)
              AND (:status IS NULL OR t.status = :status)
              AND (:q IS NULL OR :q = ''
                   OR LOWER(COALESCE(t.providerPaymentId, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR CAST(t.userId AS string) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY t.createdAt DESC
            """)
    Page<PaymentTransaction> searchAdminTransactions(
            @Param("mode") PaymentMode mode,
            @Param("status") PaymentStatus status,
            @Param("q") String query,
            Pageable pageable);

    List<PaymentTransaction> findAllByCreatedAtBetweenOrderByCreatedAtAsc(Instant from, Instant to);
}
