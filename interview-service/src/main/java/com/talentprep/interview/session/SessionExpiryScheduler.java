package com.talentprep.interview.session;

import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.repository.InterviewSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Periodically checks active interview sessions and enforces server-authoritative
 * duration expiry even when the candidate stops sending commands or disconnects.
 */
@Component
public class SessionExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(SessionExpiryScheduler.class);

    private final InterviewSessionRepository sessionRepository;
    private final QuestionFlowCoordinator coordinator;

    public SessionExpiryScheduler(
            InterviewSessionRepository sessionRepository,
            QuestionFlowCoordinator coordinator) {
        this.sessionRepository = sessionRepository;
        this.coordinator = coordinator;
    }

    @Scheduled(fixedDelayString = "${talentprep.interview.expiry-check-interval-ms:5000}")
    public void enforceExpiredSessions() {
        List<InterviewSession> candidates = sessionRepository.findAllByStatusIn(
                List.of(InterviewStatus.IN_PROGRESS, InterviewStatus.ROUND_TRANSITION, InterviewStatus.COMPLETED));
        if (candidates.isEmpty()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        for (InterviewSession session : candidates) {
            try {
                if (session.getStatus() == InterviewStatus.COMPLETED || session.isTimeExpired(now)) {
                    coordinator.expireSessionIfElapsed(session.getId());
                }
            } catch (Exception ex) {
                log.warn("Failed periodic expiry/recovery check for session {}: {}", session.getId(), ex.getMessage());
            }
        }
    }
}
