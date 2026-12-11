package com.talentprep.payment.repository;

import com.talentprep.payment.entity.WebhookEvent;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.WebhookProcessingStatus;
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

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    Optional<WebhookEvent> findByProviderAndProviderEventId(PaymentProvider provider, String providerEventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM WebhookEvent w WHERE w.provider = :provider AND w.providerEventId = :providerEventId")
    Optional<WebhookEvent> findByProviderAndProviderEventIdForUpdate(
            @Param("provider") PaymentProvider provider,
            @Param("providerEventId") String providerEventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM WebhookEvent w WHERE w.id = :id")
    Optional<WebhookEvent> findByIdForUpdate(@Param("id") UUID id);

    List<WebhookEvent> findTop50ByProcessingStatusAndNextAttemptAtBeforeOrderByReceivedAtAsc(
            WebhookProcessingStatus status, Instant now);

    @Query("""
            SELECT w FROM WebhookEvent w
            WHERE (w.processingStatus = com.talentprep.payment.entity.enums.WebhookProcessingStatus.RETRY_SCHEDULED
                   AND (w.nextAttemptAt IS NULL OR w.nextAttemptAt <= :now))
               OR w.processingStatus = com.talentprep.payment.entity.enums.WebhookProcessingStatus.RECEIVED
               OR (w.processingStatus = com.talentprep.payment.entity.enums.WebhookProcessingStatus.PROCESSING
                   AND (w.processingLeaseUntil IS NULL OR w.processingLeaseUntil <= :now))
            ORDER BY w.receivedAt ASC
            """)
    List<WebhookEvent> findRecoverableEvents(@Param("now") Instant now, Pageable pageable);

    Page<WebhookEvent> findAllByOrderByReceivedAtDesc(Pageable pageable);

    Page<WebhookEvent> findAllByProcessingStatusOrderByReceivedAtDesc(WebhookProcessingStatus status, Pageable pageable);

    long countByProcessingStatus(WebhookProcessingStatus status);
}
