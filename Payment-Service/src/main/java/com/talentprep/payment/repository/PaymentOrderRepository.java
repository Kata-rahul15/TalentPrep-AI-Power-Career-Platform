package com.talentprep.payment.repository;

import com.talentprep.payment.entity.PaymentOrder;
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

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, UUID> {

    Optional<PaymentOrder> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PaymentOrder o WHERE o.userId = :userId AND o.idempotencyKey = :idempotencyKey")
    Optional<PaymentOrder> findByUserIdAndIdempotencyKeyForUpdate(
            @Param("userId") UUID userId,
            @Param("idempotencyKey") String idempotencyKey);

    Optional<PaymentOrder> findByProviderAndProviderOrderId(PaymentProvider provider, String providerOrderId);

    Optional<PaymentOrder> findByProviderAndReceipt(PaymentProvider provider, String receipt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PaymentOrder o WHERE o.id = :id")
    Optional<PaymentOrder> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PaymentOrder o WHERE o.provider = :provider AND o.providerOrderId = :providerOrderId")
    Optional<PaymentOrder> findByProviderAndProviderOrderIdForUpdate(
            @Param("provider") PaymentProvider provider,
            @Param("providerOrderId") String providerOrderId);

    Page<PaymentOrder> findAllByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    List<PaymentOrder> findTop50ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            List<PaymentStatus> statuses, Instant updatedBefore);

    List<PaymentOrder> findTop50ByStatusAndExpiresAtBefore(PaymentStatus status, Instant expiresBefore);

    List<PaymentOrder> findTop50ByStatusInAndExpiresAtBefore(List<PaymentStatus> statuses, Instant expiresBefore);

    long countByPaymentModeAndStatus(PaymentMode paymentMode, PaymentStatus status);
}
