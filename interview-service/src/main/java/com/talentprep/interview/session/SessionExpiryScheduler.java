package com.talentprep.interview.session;

import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.repository.InterviewSessionRepository;
import com.talentprep.interview.usage.EntitlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Periodically checks active and unstarted interview sessions, enforces server-authoritative
 * duration expiry, releases abandoned CREATED reservations, and reconciles pending quota calls.
 */
@Component
public class SessionExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(SessionExpiryScheduler.class);

    private final InterviewSessionRepository sessionRepository;
    private final QuestionFlowCoordinator coordinator;
    private InterviewSessionLifecycleService lifecycleService;
    private EntitlementService entitlementService;

    public SessionExpiryScheduler(
            InterviewSessionRepository sessionRepository,
            QuestionFlowCoordinator coordinator) {
        this.sessionRepository = sessionRepository;
        this.coordinator = coordinator;
    }

    @Autowired(required = false)
    public void setLifecycleService(InterviewSessionLifecycleService lifecycleService) {
        this.lifecycleService = lifecycleService;
    }

    @Autowired(required = false)
    public void setEntitlementService(EntitlementService entitlementService) {
        this.entitlementService = entitlementService;
    }

    @Scheduled(fixedDelayString = "${talentprep.interview.expiry-check-interval-ms:5000}")
    public void enforceExpiredSessions() {
        LocalDateTime now = LocalDateTime.now();

        List<InterviewSession> candidates = sessionRepository.findAllByStatusIn(
                List.of(InterviewStatus.IN_PROGRESS, InterviewStatus.ROUND_TRANSITION, InterviewStatus.COMPLETED));
        for (InterviewSession session : candidates) {
            try {
                if (session.getStatus() == InterviewStatus.COMPLETED || session.isTimeExpired(now)) {
                    coordinator.expireSessionIfElapsed(session.getId());
                }
            } catch (Exception ex) {
                log.warn("Failed periodic expiry/recovery check for session {}: {}", session.getId(), ex.getMessage());
            }
        }

        if (lifecycleService != null) {
            List<InterviewSession> abandonedCreated = sessionRepository.findAllByStatusAndExpiresAtBefore(
                    InterviewStatus.CREATED, now);
            for (InterviewSession created : abandonedCreated) {
                try {
                    lifecycleService.cancelUnstartedSession(created.getId(), created.getUserId());
                } catch (Exception ex) {
                    log.warn("Failed expiring abandoned CREATED session {}: {}", created.getId(), ex.getMessage());
                }
            }
        }

        reconcilePendingQuotaFinalizations();
    }

    public void reconcilePendingQuotaFinalizations() {
        if (entitlementService == null) {
            return;
        }
        List<InterviewSession> pending = sessionRepository.findByQuotaStatusIn(
                List.of("CONSUME_PENDING", "RELEASE_PENDING"), PageRequest.of(0, 50));
        for (InterviewSession session : pending) {
            if (session.getQuotaReservationId() == null) {
                continue;
            }
            if ("CONSUME_PENDING".equals(session.getQuotaStatus())) {
                if (entitlementService.consumeRemoteQuota(session.getQuotaReservationId(), session.getId())) {
                    session.setQuotaStatus("CONSUMED");
                    sessionRepository.save(session);
                }
            } else if ("RELEASE_PENDING".equals(session.getQuotaStatus())) {
                if (entitlementService.releaseRemoteQuota(session.getQuotaReservationId(), "Abandoned or cancelled session")) {
                    session.setQuotaStatus("RELEASED");
                    sessionRepository.save(session);
                }
            }
        }
    }
}
