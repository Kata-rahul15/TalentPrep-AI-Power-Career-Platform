package com.talentprep.payment;

import com.talentprep.payment.client.AuthServiceInternalClient;
import com.talentprep.payment.dto.internal.EntitlementOutboxPayload;
import com.talentprep.payment.entity.OutboxEvent;
import com.talentprep.payment.entity.ScheduledJobExecution;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.repository.OutboxEventRepository;
import com.talentprep.payment.repository.ScheduledJobExecutionRepository;
import com.talentprep.payment.service.OutboxService;
import com.talentprep.payment.service.ScheduledJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class ScheduledJobAndOutboxTest {

    @Autowired private ScheduledJobService jobService;
    @Autowired private ScheduledJobExecutionRepository jobRepository;
    @Autowired private OutboxService outboxService;
    @Autowired private OutboxEventRepository outboxRepository;

    @MockitoBean private AuthServiceInternalClient authClient;

    @BeforeEach
    void cleanOutbox() {
        outboxRepository.deleteAll();
    }

    @Test
    void scheduledJobPreventsDuplicateRunAndRecoversExpiredLease() {
        String key = "exec-" + UUID.randomUUID();
        AtomicInteger counter = new AtomicInteger(0);

        boolean first = jobService.runWithLease("TEST_JOB", key, () -> counter.incrementAndGet());
        boolean second = jobService.runWithLease("TEST_JOB", key, () -> counter.incrementAndGet());

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(counter.get()).isEqualTo(1);

        String staleKey = "stale-" + UUID.randomUUID();
        jobRepository.save(ScheduledJobExecution.builder()
                .jobName("TEST_JOB")
                .executionKey(staleKey)
                .status(JobExecutionStatus.RUNNING)
                .lockedBy("dead-pod")
                .leaseUntil(Instant.now().minusSeconds(60))
                .startedAt(Instant.now().minusSeconds(120))
                .attempts(1)
                .processedCount(0)
                .build());

        boolean recovered = jobService.runWithLease("TEST_JOB", staleKey, () -> 5);
        assertThat(recovered).isTrue();
        ScheduledJobExecution done = jobRepository.findByJobNameAndExecutionKey("TEST_JOB", staleKey).orElseThrow();
        assertThat(done.getStatus()).isEqualTo(JobExecutionStatus.SUCCEEDED);
        assertThat(done.getProcessedCount()).isEqualTo(5);
    }

    @Test
    void outboxRetriesAndDeliversOrDeadLetters() {
        String eventId = "evt-" + UUID.randomUUID();
        outboxService.enqueueEntitlementEvent(new EntitlementOutboxPayload(
                eventId, UUID.randomUUID(), "SUBSCRIPTION_ACTIVATED", UUID.randomUUID(),
                PlanCode.PRO, SubscriptionStatus.ACTIVE, SubscriptionSource.PAID, 1L,
                Instant.now(), Instant.now().plusSeconds(86400), "corr-1"));

        doThrow(new RuntimeException("Auth down")).when(authClient).syncEntitlement(any());

        int firstPass = outboxService.deliverPendingBatch();
        assertThat(firstPass).isZero();

        OutboxEvent pending = outboxRepository.findAll().stream()
                .filter(e -> e.getEventId().equals(eventId)).findFirst().orElseThrow();
        assertThat(pending.getAttempts()).isEqualTo(1);
        pending.setNextAttemptAt(Instant.now().minusSeconds(1));
        outboxRepository.save(pending);

        reset(authClient);
        doNothing().when(authClient).syncEntitlement(any());

        int secondPass = outboxService.deliverPendingBatch();
        assertThat(secondPass).isEqualTo(1);

        OutboxEvent delivered = outboxRepository.findById(pending.getId()).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo(OutboxStatus.DELIVERED);
    }
}
