package com.talentprep.payment.service;

import com.talentprep.payment.client.AuthServiceInternalClient;
import com.talentprep.payment.config.JobsProperties;
import com.talentprep.payment.dto.internal.EntitlementOutboxPayload;
import com.talentprep.payment.dto.internal.UsageSyncOutboxPayload;
import com.talentprep.payment.entity.OutboxEvent;
import com.talentprep.payment.entity.enums.OutboxStatus;
import com.talentprep.payment.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);
    private static final long PROCESSING_LEASE_SECONDS = 120L;
    public static final String AGGREGATE_SUBSCRIPTION = "SUBSCRIPTION";
    public static final String AGGREGATE_USAGE_SYNC = "USAGE_SYNC";

    private final OutboxEventRepository outboxRepository;
    private final AuthServiceInternalClient authClient;
    private final ObjectMapper objectMapper;
    private final JobsProperties jobsProperties;
    private TransactionTemplate transactionTemplate;

    public OutboxService(
            OutboxEventRepository outboxRepository,
            AuthServiceInternalClient authClient,
            ObjectMapper objectMapper,
            JobsProperties jobsProperties) {
        this.outboxRepository = outboxRepository;
        this.authClient = authClient;
        this.objectMapper = objectMapper;
        this.jobsProperties = jobsProperties;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            this.transactionTemplate = new TransactionTemplate(transactionManager);
        }
    }

    @Transactional
    public void enqueueEntitlementEvent(EntitlementOutboxPayload payload) {
        try {
            String eventId = payload.eventId() != null ? payload.eventId() : UUID.randomUUID().toString();
            if (outboxRepository.existsByEventId(eventId)) {
                return;
            }
            String json = objectMapper.writeValueAsString(payload);
            OutboxEvent event = OutboxEvent.builder()
                    .eventId(eventId)
                    .aggregateType(AGGREGATE_SUBSCRIPTION)
                    .aggregateId(payload.userId().toString())
                    .eventType(payload.eventType())
                    .targetService("AUTH_SERVICE")
                    .payload(json)
                    .status(OutboxStatus.PENDING)
                    .attempts(0)
                    .nextAttemptAt(Instant.now())
                    .build();
            outboxRepository.save(event);
        } catch (DataIntegrityViolationException duplicate) {
            log.debug("[OUTBOX] Duplicate entitlement eventId skipped.");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to enqueue outbox event", ex);
        }
    }

    @Transactional
    public void enqueueUsageSyncEvent(UsageSyncOutboxPayload payload) {
        try {
            String eventId = payload.eventId() != null ? payload.eventId() : UUID.randomUUID().toString();
            if (outboxRepository.existsByEventId(eventId)) {
                return;
            }
            String json = objectMapper.writeValueAsString(payload);
            OutboxEvent event = OutboxEvent.builder()
                    .eventId(eventId)
                    .aggregateType(AGGREGATE_USAGE_SYNC)
                    .aggregateId(payload.userId().toString())
                    .eventType("USAGE_DELTA_SYNC")
                    .targetService("AUTH_SERVICE")
                    .payload(json)
                    .status(OutboxStatus.PENDING)
                    .attempts(0)
                    .nextAttemptAt(Instant.now())
                    .build();
            outboxRepository.save(event);
            log.info("[AUTH_USAGE_SYNC] enqueued correlationId={} userId={} batchId={} deltaRequests={} deltaCost={} currency={}",
                    eventId, payload.userId(), payload.batchId(), payload.deltaRequests(),
                    payload.deltaCostUsd(), payload.currency());
        } catch (DataIntegrityViolationException duplicate) {
            log.debug("[OUTBOX] Duplicate usage sync eventId skipped: {}", payload.eventId());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to enqueue usage sync outbox event", ex);
        }
    }

    public int deliverPendingBatch() {
        recoverStuckProcessingEvents();
        List<OutboxEvent> due = claimDueEvents(Math.max(1, jobsProperties.getOutboxBatchSize()));
        int delivered = 0;

        for (OutboxEvent event : due) {
            try {
                if (AGGREGATE_USAGE_SYNC.equals(event.getAggregateType())) {
                    UsageSyncOutboxPayload payload = objectMapper.readValue(event.getPayload(), UsageSyncOutboxPayload.class);
                    authClient.syncUsage(payload);
                    log.info("[AUTH_INTEGRATION] correlationId={} userId={} updateType=USAGE_SYNC status=DELIVERED retryCount={}",
                            event.getEventId(), payload.userId(), event.getAttempts());
                } else {
                    EntitlementOutboxPayload payload = objectMapper.readValue(event.getPayload(), EntitlementOutboxPayload.class);
                    authClient.syncEntitlement(payload);
                    log.info("[AUTH_INTEGRATION] correlationId={} userId={} updateType={} status=DELIVERED retryCount={}",
                            event.getEventId(), payload.userId(), payload.eventType(), event.getAttempts());
                }
                markDelivered(event.getId());
                delivered++;
            } catch (Exception ex) {
                markFailure(event.getId(), ex);
            }
        }
        return delivered;
    }

    private List<OutboxEvent> claimDueEvents(int batchSize) {
        return runInTx(() -> {
            Instant now = Instant.now();
            List<OutboxEvent> due = outboxRepository.findDuePendingEvents(now, PageRequest.of(0, batchSize));
            if (due.isEmpty()) {
                return List.of();
            }
            Instant leaseUntil = now.plusSeconds(PROCESSING_LEASE_SECONDS);
            for (OutboxEvent event : due) {
                event.setStatus(OutboxStatus.PROCESSING);
                event.setNextAttemptAt(leaseUntil);
            }
            return outboxRepository.saveAll(due);
        });
    }

    private void markDelivered(UUID eventRowId) {
        runInTx(() -> {
            outboxRepository.findById(eventRowId).ifPresent(event -> {
                event.setStatus(OutboxStatus.DELIVERED);
                event.setProcessedAt(Instant.now());
                event.setLastError(null);
                outboxRepository.save(event);
            });
            return null;
        });
    }

    private void markFailure(UUID eventRowId, Exception ex) {
        runInTx(() -> {
            outboxRepository.findById(eventRowId).ifPresent(event -> {
                int attempts = event.getAttempts() + 1;
                event.setAttempts(attempts);
                event.setLastError(ex.getMessage());
                if (attempts >= jobsProperties.getOutboxMaxAttempts()) {
                    event.setStatus(OutboxStatus.DEAD_LETTER);
                    log.error("[OUTBOX] service=PAYMENT_SERVICE correlationId={} userId={} updateType={} stage=AUTH_SYNC exception={} retryCount={} status=DEAD_LETTER error={}",
                            event.getEventId(), event.getAggregateId(), event.getEventType(),
                            ex.getClass().getSimpleName(), attempts, ex.getMessage());
                } else {
                    long backoffSec = Math.min(300L, (long) Math.pow(2, attempts) * 5L);
                    Instant nextRetry = Instant.now().plusSeconds(backoffSec);
                    event.setStatus(OutboxStatus.PENDING);
                    event.setNextAttemptAt(nextRetry);
                    log.warn("[OUTBOX] Delivery failed for correlationId={} userId={} updateType={} retryCount={} nextRetryAt={} error={}",
                            event.getEventId(), event.getAggregateId(), event.getEventType(),
                            attempts, nextRetry, ex.getMessage());
                }
                outboxRepository.save(event);
            });
            return null;
        });
    }

    private int recoverStuckProcessingEvents() {
        return runInTx(() -> {
            Instant cutoff = Instant.now().minusSeconds(PROCESSING_LEASE_SECONDS);
            List<OutboxEvent> stuck = outboxRepository.findStuckProcessingEvents(cutoff, PageRequest.of(0, 50));
            if (stuck.isEmpty()) return 0;
            Instant now = Instant.now();
            for (OutboxEvent event : stuck) {
                event.setStatus(OutboxStatus.PENDING);
                event.setNextAttemptAt(now);
            }
            outboxRepository.saveAll(stuck);
            log.warn("[OUTBOX] Recovered {} stuck PROCESSING outbox events.", stuck.size());
            return stuck.size();
        });
    }

    private <T> T runInTx(Supplier<T> work) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> work.get());
        }
        return work.get();
    }

    @Transactional
    public int requeueDeadLetterEvents(int limit) {
        List<OutboxEvent> deadLetters = outboxRepository.findTop50ByStatusOrderByCreatedAtDesc(OutboxStatus.DEAD_LETTER);
        int count = 0;
        for (OutboxEvent event : deadLetters) {
            if (count >= Math.max(1, limit)) break;
            event.setStatus(OutboxStatus.PENDING);
            event.setAttempts(0);
            event.setNextAttemptAt(Instant.now());
            outboxRepository.save(event);
            count++;
        }
        return count;
    }
}
