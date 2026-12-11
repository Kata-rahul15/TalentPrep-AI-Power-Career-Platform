package com.talentprep.interview.session;

import com.talentprep.interview.agent.dto.ConversationTurn;
import com.talentprep.interview.config.InterviewPolicyProperties;
import com.talentprep.interview.context.dto.CandidateContext;
import com.talentprep.interview.entity.InterviewRound;
import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.entity.enums.RoundType;
import com.talentprep.interview.repository.InterviewQuestionRepository;
import com.talentprep.interview.repository.InterviewRoundRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
public class QuestionPreparationWorker {

    private static final Logger log = LoggerFactory.getLogger(QuestionPreparationWorker.class);

    private final InterviewSessionRepository sessionRepository;
    private final InterviewRoundRepository roundRepository;
    private final InterviewQuestionRepository questionRepository;
    private final InterviewQuestionService questionService;
    private final QuestionFlowCoordinator coordinator;
    private final AsyncInterviewTaskStateService taskStateService;
    private final InterviewPolicyProperties policyProperties;

    public QuestionPreparationWorker(
            InterviewSessionRepository sessionRepository,
            InterviewRoundRepository roundRepository,
            InterviewQuestionRepository questionRepository,
            InterviewQuestionService questionService,
            QuestionFlowCoordinator coordinator,
            AsyncInterviewTaskStateService taskStateService,
            InterviewPolicyProperties policyProperties) {
        this.sessionRepository = sessionRepository;
        this.roundRepository = roundRepository;
        this.questionRepository = questionRepository;
        this.questionService = questionService;
        this.coordinator = coordinator;
        this.taskStateService = taskStateService;
        this.policyProperties = policyProperties != null ? policyProperties : new InterviewPolicyProperties();
    }

    @Async("questionExecutor")
    public void prepareNextMainQuestionAsync(
            UUID taskId,
            UUID sessionId,
            UUID roundId,
            UUID rootQuestionId,
            CandidateContext context,
            List<ConversationTurn> history) {
        try {
            if (!taskStateService.markRunningIfRunnable(taskId)) {
                log.info("Skipping preparation task {} because it is already terminal", taskId);
                return;
            }

            if (questionRepository.existsByPreparedForQuestionId(rootQuestionId)) {
                coordinator.onMainQuestionPrepared(taskId, sessionId, rootQuestionId);
                return;
            }

            InterviewSession session = sessionRepository.findById(sessionId)
                    .orElseThrow(() -> new IllegalStateException("Interview session not found: " + sessionId));
            InterviewRound round = roundRepository.findById(roundId)
                    .orElseThrow(() -> new IllegalStateException("Interview round not found: " + roundId));

            LocalDateTime now = LocalDateTime.now();
            if (isIneligibleForNextMain(session, round, now)) {
                coordinator.onMainQuestionPrepared(taskId, sessionId, rootQuestionId);
                return;
            }

            // Note: InterviewQuestionService.prepareNextMainQuestion executes the LLM outside locks, then locks round briefly
            questionService.prepareNextMainQuestion(session, round, context, history, rootQuestionId, taskId);
            coordinator.onMainQuestionPrepared(taskId, sessionId, rootQuestionId);
            log.info("Prepared next main question for root question {}", rootQuestionId);
        } catch (Exception ex) {
            log.error("Next main question preparation failed for root question {}", rootQuestionId, ex);
            coordinator.onPreparationFailed(taskId, sessionId, rootQuestionId,
                    "NEXT_QUESTION_PREPARATION_FAILED", ex.getMessage());
        }
    }

    private boolean isIneligibleForNextMain(InterviewSession session, InterviewRound targetRound, LocalDateTime now) {
        if (session.getStatus() != InterviewStatus.IN_PROGRESS && session.getStatus() != InterviewStatus.ROUND_TRANSITION) {
            return true;
        }
        if (session.isTimeExpired(now)) {
            return true;
        }
        long deliveredInRound = questionRepository.countDeliveredPrimaryByRoundId(targetRound.getId());
        int targetCount = targetRound.getTargetQuestionCount() != null ? targetRound.getTargetQuestionCount() : 1;
        if (deliveredInRound >= targetCount) {
            return true;
        }
        if (targetRound.getRoundType() != RoundType.CODING && session.getDurationMinutes() != null) {
            var profile = policyProperties.getConversationalProfiles().get(session.getDurationMinutes());
            if (profile != null) {
                long totalPrimaries = questionRepository.countDeliveredPrimaryBySessionId(session.getId());
                long totalDelivered = questionRepository.countDeliveredBySessionId(session.getId());
                if (totalPrimaries >= profile.getPrimaryQuestions() || totalDelivered >= profile.getMaxTotalQuestions()) {
                    return true;
                }
            }
        }
        return false;
    }
}
