package com.talentprep.interview.session;

import com.talentprep.interview.config.InterviewPolicyProperties;
import com.talentprep.interview.dto.response.InterviewQuestionResponse;
import com.talentprep.interview.entity.AnswerEvaluation;
import com.talentprep.interview.entity.AsyncInterviewTask;
import com.talentprep.interview.entity.InterviewAnswer;
import com.talentprep.interview.entity.InterviewQuestion;
import com.talentprep.interview.entity.InterviewReport;
import com.talentprep.interview.entity.InterviewRound;
import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.DifficultyLevel;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.entity.enums.QuestionStatus;
import com.talentprep.interview.entity.enums.RoundStatus;
import com.talentprep.interview.entity.enums.RoundType;
import com.talentprep.interview.entity.enums.TaskStatus;
import com.talentprep.interview.entity.enums.TaskType;
import com.talentprep.interview.evaluation.ReportGenerationService;
import com.talentprep.interview.repository.AsyncInterviewTaskRepository;
import com.talentprep.interview.repository.InterviewQuestionRepository;
import com.talentprep.interview.repository.InterviewReportRepository;
import com.talentprep.interview.repository.InterviewRoundRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
import com.talentprep.interview.websocket.dto.InterviewEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Coordinates the asynchronous question/evaluation branches, enforces canonical DB lock order
 * (InterviewSession -> InterviewRound -> InterviewQuestion -> AsyncInterviewTask),
 * runs the multi-task completion barrier + atomic/recoverable report generation,
 * handles server-authoritative expiry, and publishes all events post-commit.
 */
@Service
public class QuestionFlowCoordinator {

    private static final Logger log = LoggerFactory.getLogger(QuestionFlowCoordinator.class);
    private static final String USER_DESTINATION = "/queue/interviews/events";

    private final InterviewQuestionRepository questionRepository;
    private final InterviewSessionRepository sessionRepository;
    private final InterviewRoundRepository roundRepository;
    private final AsyncInterviewTaskRepository taskRepository;
    private final InterviewReportRepository reportRepository;
    private final InterviewQuestionService questionService;
    private final ReportGenerationService reportGenerationService;
    private final InterviewPolicyProperties policyProperties;
    private final SimpMessagingTemplate messagingTemplate;

    @Autowired
    public QuestionFlowCoordinator(
            InterviewQuestionRepository questionRepository,
            InterviewSessionRepository sessionRepository,
            InterviewRoundRepository roundRepository,
            AsyncInterviewTaskRepository taskRepository,
            InterviewReportRepository reportRepository,
            InterviewQuestionService questionService,
            ReportGenerationService reportGenerationService,
            InterviewPolicyProperties policyProperties,
            SimpMessagingTemplate messagingTemplate) {
        this.questionRepository = questionRepository;
        this.sessionRepository = sessionRepository;
        this.roundRepository = roundRepository;
        this.taskRepository = taskRepository;
        this.reportRepository = reportRepository;
        this.questionService = questionService;
        this.reportGenerationService = reportGenerationService;
        this.policyProperties = policyProperties != null ? policyProperties : new InterviewPolicyProperties();
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public void onEvaluationCompleted(UUID taskId, UUID sessionId, UUID answerId, UUID questionId) {
        InterviewSession session = lockSessionOrNull(sessionId, questionId);
        if (session == null) return;

        InterviewQuestion question = questionRepository.findByIdForUpdate(questionId)
                .or(() -> questionRepository.findById(questionId))
                .orElse(null);
        markTaskTerminalInLockedTx(taskId, TaskStatus.COMPLETED, null, null);

        InterviewAnswer answer = question != null ? question.getAnswer() : null;
        AnswerEvaluation evaluation = answer != null ? answer.getEvaluation() : null;
        Map<String, Object> evalPayload = evaluation != null ? buildEvaluationPayload(answerId, questionId, evaluation) : null;

        boolean completedNow = tryCompleteSessionIfReadyLocked(session, LocalDateTime.now());
        SessionEventSnapshot snapshot = snapshot(session);

        afterCommit(() -> {
            if (evalPayload != null) {
                publish(snapshot, "ANSWER_EVALUATED", evalPayload);
            }
            if (completedNow) {
                publishCompletion(snapshot);
            }
        });
    }

    @Transactional
    public void onEvaluationFailed(UUID taskId, UUID sessionId, UUID questionId, String code, String message) {
        InterviewSession session = lockSessionOrNull(sessionId, questionId);
        if (session == null) return;

        markTaskTerminalInLockedTx(taskId, TaskStatus.FAILED, code, message);
        boolean completedNow = tryCompleteSessionIfReadyLocked(session, LocalDateTime.now());
        SessionEventSnapshot snapshot = snapshot(session);

        afterCommit(() -> {
            if (questionId != null) {
                publishError(snapshot, questionId, code, message);
            }
            if (completedNow) {
                publishCompletion(snapshot);
            }
        });
    }

    @Transactional
    public void resolveRootDecision(UUID rootQuestionId, String decision) {
        UUID sessionId = resolveSessionIdFromQuestion(rootQuestionId);
        if (sessionId == null) return;
        InterviewSession session = sessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) return;

        if ("MOVE_ON".equals(decision)) {
            resolveMoveOnInternal(session, null, rootQuestionId, LocalDateTime.now());
        } else {
            InterviewQuestion root = questionRepository.findByIdForUpdate(rootQuestionId).orElse(null);
            if (root != null) {
                root.setFollowUpDecision(decision);
                questionRepository.save(root);
            }
        }
    }

    @Transactional
    public void resolveMoveOn(UUID taskId, UUID sessionId, UUID rootQuestionId) {
        InterviewSession session = lockSessionOrNull(sessionId, rootQuestionId);
        if (session == null) return;
        resolveMoveOnInternal(session, taskId, rootQuestionId, LocalDateTime.now());
    }

    @Transactional
    public void persistAndDeliverFollowUp(
            UUID taskId,
            UUID sessionId,
            UUID roundId,
            UUID rootQuestionId,
            UUID triggeringAnswerId,
            String questionCategory,
            String difficulty,
            int nextDepth,
            String topic,
            String questionText) {

        InterviewSession session = sessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) return;

        LocalDateTime now = LocalDateTime.now();
        if (isTerminalSessionStatus(session.getStatus())) {
            markTaskTerminalInLockedTx(taskId, TaskStatus.FAILED, "SESSION_TERMINATED",
                    "Session already ended before follow-up could be persisted.");
            tryRecoverMissingReportLocked(session);
            return;
        }

        if (session.isTimeExpired(now)) {
            markTaskTerminalInLockedTx(taskId, TaskStatus.FAILED, "SESSION_EXPIRED",
                    "Session duration elapsed before follow-up could be delivered.");
            expireSessionLocked(session, now);
            return;
        }

        InterviewQuestion existingFollowUp = questionRepository.findByTriggeringAnswerId(triggeringAnswerId).orElse(null);
        if (existingFollowUp != null) {
            markTaskTerminalInLockedTx(taskId, TaskStatus.COMPLETED, null, null);
            if (existingFollowUp.getQuestionStatus() == QuestionStatus.READY) {
                deliverReadyFollowUpLocked(session, existingFollowUp, now);
            }
            return;
        }

        InterviewRound lockedRound = roundRepository.findByIdForUpdate(roundId).orElse(null);
        InterviewQuestion root = questionRepository.findByIdForUpdate(rootQuestionId).orElse(null);
        if (lockedRound == null || root == null) {
            markTaskTerminalInLockedTx(taskId, TaskStatus.FAILED, "ENTITY_NOT_FOUND", "Round or root question missing.");
            return;
        }

        if (!canAskFollowUpLocked(session, lockedRound, root, nextDepth, now)) {
            resolveMoveOnInternal(session, taskId, rootQuestionId, now);
            return;
        }

        int nextOrder = questionRepository.findAllByRoundIdOrderByQuestionOrderAsc(lockedRound.getId()).size() + 1;
        InterviewQuestion followUp = InterviewQuestion.builder()
                .round(lockedRound)
                .parentQuestionId(rootQuestionId)
                .triggeringAnswerId(triggeringAnswerId)
                .depth(nextDepth)
                .topic(topic)
                .questionOrder(nextOrder)
                .questionText(questionText)
                .questionCategory(questionCategory)
                .difficulty(difficulty != null ? difficulty : (session.getDifficulty() != null ? session.getDifficulty().name() : null))
                .isFollowUp(true)
                .deliveredAt(now)
                .questionStatus(QuestionStatus.PENDING)
                .build();
        followUp = questionRepository.saveAndFlush(followUp);

        root.setFollowUpDecision("ASK_FOLLOW_UP");
        questionRepository.saveAndFlush(root);

        session.setCurrentQuestionId(followUp.getId());
        session.setTurnSequence((session.getTurnSequence() == null ? 0 : session.getTurnSequence()) + 1);
        sessionRepository.save(session);

        markTaskTerminalInLockedTx(taskId, TaskStatus.COMPLETED, null, null);

        InterviewQuestionResponse response = questionService.toResponse(followUp, lockedRound, session);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publish(snapshot, "FOLLOW_UP_READY", response));
        log.info("Persisted and delivered follow-up {} for session {}", followUp.getId(), sessionId);
    }

    @Transactional
    public void onMainQuestionPrepared(UUID rootQuestionId) {
        onMainQuestionPrepared(null, null, rootQuestionId);
    }

    @Transactional
    public void onMainQuestionPrepared(UUID taskId, UUID sessionId, UUID rootQuestionId) {
        InterviewSession session = lockSessionOrNull(sessionId, rootQuestionId);
        if (session == null) return;

        markTaskTerminalInLockedTx(taskId, TaskStatus.COMPLETED, null, null);
        LocalDateTime now = LocalDateTime.now();

        if (isTerminalSessionStatus(session.getStatus())) {
            deletePreparedQuestionForRootLocked(rootQuestionId);
            tryRecoverMissingReportLocked(session);
            return;
        }

        if (session.isTimeExpired(now)) {
            expireSessionLocked(session, now);
            return;
        }

        InterviewQuestion root = questionRepository.findByIdForUpdate(rootQuestionId).orElse(null);
        if (root != null && "MOVE_ON".equals(root.getFollowUpDecision())) {
            deliverPreparedMainQuestionLocked(session, root, now);
        }
    }

    @Transactional
    public void onPreparationFailed(UUID taskId, UUID sessionId, UUID rootQuestionId, String code, String message) {
        InterviewSession session = lockSessionOrNull(sessionId, rootQuestionId);
        if (session == null) return;

        markTaskTerminalInLockedTx(taskId, TaskStatus.FAILED, code, message);
        LocalDateTime now = LocalDateTime.now();

        if (isTerminalSessionStatus(session.getStatus())) {
            tryRecoverMissingReportLocked(session);
            return;
        }

        if (session.isTimeExpired(now)) {
            expireSessionLocked(session, now);
            return;
        }

        InterviewQuestion prepared = questionRepository
                .findFirstByPreparedForQuestionIdAndQuestionStatusOrderByQuestionOrderAsc(
                        rootQuestionId, QuestionStatus.READY).orElse(null);
        if (prepared != null) {
            InterviewQuestion root = questionRepository.findByIdForUpdate(rootQuestionId).orElse(null);
            if (root != null && "MOVE_ON".equals(root.getFollowUpDecision())) {
                deliverPreparedMainQuestionLocked(session, root, now);
            }
            return;
        }

        boolean completedNow = tryCompleteSessionIfReadyLocked(session, now);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> {
            if (completedNow) {
                publishCompletion(snapshot);
            } else {
                publishError(snapshot, rootQuestionId, code, message);
            }
        });
    }

    @Transactional
    public void deliverFollowUp(UUID followUpQuestionId) {
        UUID sessionId = resolveSessionIdFromQuestion(followUpQuestionId);
        if (sessionId == null) return;
        InterviewSession session = sessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) return;

        InterviewQuestion question = questionRepository.findByIdForUpdate(followUpQuestionId).orElse(null);
        if (question == null || question.getQuestionStatus() != QuestionStatus.READY) return;

        deliverReadyFollowUpLocked(session, question, LocalDateTime.now());
    }

    @Transactional
    public void publishEvaluation(UUID answerId, UUID questionId, AnswerEvaluation evaluation) {
        UUID sessionId = resolveSessionIdFromQuestion(questionId);
        if (sessionId == null || evaluation == null) return;
        InterviewSession session = sessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) return;

        Map<String, Object> payload = buildEvaluationPayload(answerId, questionId, evaluation);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publish(snapshot, "ANSWER_EVALUATED", payload));
    }

    @Transactional
    public void publishError(UUID questionId, String code, String message) {
        if (questionId == null) return;
        UUID sessionId = resolveSessionIdFromQuestion(questionId);
        if (sessionId == null) return;
        InterviewSession session = sessionRepository.findById(sessionId).orElse(null);
        if (session == null) return;
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publishError(snapshot, questionId, code, message));
    }

    @Transactional
    public boolean expireSessionIfElapsed(UUID sessionId) {
        InterviewSession session = sessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) return false;

        if (session.getStatus() == InterviewStatus.COMPLETED) {
            return tryRecoverMissingReportLocked(session);
        }

        if (session.getStatus() != InterviewStatus.IN_PROGRESS
                && session.getStatus() != InterviewStatus.ROUND_TRANSITION) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        if (!session.isTimeExpired(now)) {
            return false;
        }

        return expireSessionLocked(session, now);
    }

    /**
     * Enforces Safeguard B during expiry while holding the Session lock:
     * - Delivered unanswered PENDING questions -> SKIPPED
     * - Undelivered READY questions -> deleted (never marked SKIPPED)
     * - Answered questions and in-flight EVALUATION tasks -> preserved
     * - Non-evaluation tasks (FOLLOW_UP, MAIN_QUESTION_PREPARATION) -> marked FAILED (SESSION_EXPIRED)
     */
    @Transactional
    public boolean expireSessionLocked(InterviewSession session, LocalDateTime now) {
        if (session == null) return false;
        UUID sessionId = session.getId();

        if (session.getStatus() == InterviewStatus.COMPLETED) {
            return tryRecoverMissingReportLocked(session);
        }
        if (session.getStatus() == InterviewStatus.REPORT_GENERATED
                || session.getStatus() == InterviewStatus.CANCELLED
                || session.getStatus() == InterviewStatus.FAILED) {
            return false;
        }

        // 1. Delivered unanswered PENDING -> SKIPPED; undelivered READY -> delete
        markPendingSkippedAndDeleteReadyLocked(sessionId);

        // 2. Cancel non-evaluation pending/running tasks so only in-flight evaluations remain in barrier
        cancelActiveTasksLocked(sessionId,
                List.of(TaskType.FOLLOW_UP, TaskType.MAIN_QUESTION_PREPARATION),
                "SESSION_EXPIRED",
                "Interview duration expired before task delivery.");

        // 3. Complete immediately if no evaluations remain, otherwise lock out further questions while evaluation finishes
        boolean completedNow = completeOrWaitForEvaluationsLocked(session, now);
        if (completedNow) {
            SessionEventSnapshot snapshot = snapshot(session);
            afterCommit(() -> publishCompletion(snapshot));
        }
        return true;
    }

    /**
     * Completes a session atomically (used by early end and coding final submission):
     * cancels leftover non-evaluation tasks, cleans pending/ready questions, marks rounds completed,
     * generates report, and publishes INTERVIEW_COMPLETED + REPORT_READY strictly afterCommit.
     */
    @Transactional
    public InterviewReport completeSessionNowLocked(InterviewSession session, LocalDateTime now, String cancelReasonCode) {
        UUID sessionId = session.getId();
        markPendingSkippedAndDeleteReadyLocked(sessionId);
        cancelActiveTasksLocked(sessionId,
                List.of(TaskType.FOLLOW_UP, TaskType.MAIN_QUESTION_PREPARATION),
                cancelReasonCode,
                "Interview ended before task completion.");

        List<InterviewRound> rounds = roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId);
        for (InterviewRound round : rounds) {
            if (round.getStatus() == RoundStatus.IN_PROGRESS || round.getStatus() == RoundStatus.PENDING) {
                round.setStatus(RoundStatus.COMPLETED);
                if (round.getCompletedAt() == null) {
                    round.setCompletedAt(now);
                }
                roundRepository.save(round);
            }
        }

        if (session.getStatus() != InterviewStatus.REPORT_GENERATED) {
            session.setStatus(InterviewStatus.COMPLETED);
            if (session.getCompletedAt() == null) {
                session.setCompletedAt(now);
            }
            session.setPausedAt(null);
            sessionRepository.save(session);
        }

        InterviewReport report = reportGenerationService.generateReport(session);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publishCompletion(snapshot));
        return report;
    }

    /**
     * Runs the completion barrier inside an already-locked session transaction and publishes completion events post-commit.
     */
    public boolean checkAndCompleteIfReadyLocked(InterviewSession session, LocalDateTime now) {
        boolean completedNow = tryCompleteSessionIfReadyLocked(session, now);
        if (completedNow) {
            SessionEventSnapshot snapshot = snapshot(session);
            afterCommit(() -> publishCompletion(snapshot));
        }
        return completedNow;
    }

    private void resolveMoveOnInternal(InterviewSession session, UUID taskId, UUID rootQuestionId, LocalDateTime now) {
        markTaskTerminalInLockedTx(taskId, TaskStatus.COMPLETED, null, null);

        if (isTerminalSessionStatus(session.getStatus())) {
            deletePreparedQuestionForRootLocked(rootQuestionId);
            tryRecoverMissingReportLocked(session);
            return;
        }

        if (session.isTimeExpired(now)) {
            expireSessionLocked(session, now);
            return;
        }

        InterviewQuestion root = questionRepository.findByIdForUpdate(rootQuestionId).orElse(null);
        if (root == null) return;
        root.setFollowUpDecision("MOVE_ON");
        questionRepository.saveAndFlush(root);

        deliverPreparedMainQuestionLocked(session, root, now);
    }

    private void deliverReadyFollowUpLocked(InterviewSession session, InterviewQuestion followUp, LocalDateTime now) {
        UUID sessionId = session.getId();
        if (isTerminalSessionStatus(session.getStatus())) {
            questionRepository.delete(followUp);
            return;
        }
        if (session.isTimeExpired(now)) {
            questionRepository.delete(followUp);
            expireSessionLocked(session, now);
            return;
        }

        InterviewRound round = roundRepository.findByIdForUpdate(followUp.getRound().getId())
                .orElse(followUp.getRound());
        InterviewQuestion root = followUp.getParentQuestionId() != null
                ? questionRepository.findByIdForUpdate(followUp.getParentQuestionId()).orElse(null)
                : null;
        int depth = followUp.getDepth() != null ? followUp.getDepth() : 1;

        if (!canAskFollowUpLocked(session, round, root, depth, now)) {
            questionRepository.delete(followUp);
            if (root != null) {
                resolveMoveOnInternal(session, null, root.getId(), now);
            } else {
                tryCompleteSessionIfReadyLocked(session, now);
            }
            return;
        }

        followUp.setQuestionStatus(QuestionStatus.PENDING);
        followUp.setDeliveredAt(now);
        questionRepository.save(followUp);
        session.setCurrentQuestionId(followUp.getId());
        session.setTurnSequence((session.getTurnSequence() == null ? 0 : session.getTurnSequence()) + 1);
        sessionRepository.save(session);

        InterviewQuestionResponse response = questionService.toResponse(followUp, round, session);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publish(snapshot, "FOLLOW_UP_READY", response));
    }

    private void deliverPreparedMainQuestionLocked(InterviewSession session, InterviewQuestion root, LocalDateTime now) {
        UUID sessionId = session.getId();
        InterviewQuestion prepared = questionRepository
                .findFirstByPreparedForQuestionIdAndQuestionStatusOrderByQuestionOrderAsc(
                        root.getId(), QuestionStatus.READY).orElse(null);

        if (prepared == null) {
            boolean completedNow = tryCompleteSessionIfReadyLocked(session, now);
            if (completedNow) {
                SessionEventSnapshot snapshot = snapshot(session);
                afterCommit(() -> publishCompletion(snapshot));
            }
            return;
        }

        if (session.isTimeExpired(now)) {
            questionRepository.delete(prepared);
            expireSessionLocked(session, now);
            return;
        }

        if (!canDeliverPreparedMainLocked(session, prepared, now)) {
            questionRepository.delete(prepared);
            boolean completedNow = tryCompleteSessionIfReadyLocked(session, now);
            if (completedNow) {
                SessionEventSnapshot snapshot = snapshot(session);
                afterCommit(() -> publishCompletion(snapshot));
            }
            return;
        }

        // Prevent simultaneous PENDING questions
        if (!questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.PENDING).isEmpty()) {
            return;
        }

        List<InterviewRound> rounds = roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId);
        int currentIdx = session.getCurrentRoundIndex() != null ? session.getCurrentRoundIndex() : 0;
        InterviewRound currentRound = (currentIdx >= 0 && currentIdx < rounds.size())
                ? roundRepository.findByIdForUpdate(rounds.get(currentIdx).getId()).orElse(rounds.get(currentIdx))
                : null;
        InterviewRound targetRound = roundRepository.findByIdForUpdate(prepared.getRound().getId())
                .orElse(prepared.getRound());

        Map<String, Object> roundCompletedPayload = null;
        if (currentRound != null && !currentRound.getId().equals(targetRound.getId())) {
            currentRound.setStatus(RoundStatus.COMPLETED);
            if (currentRound.getCompletedAt() == null) {
                currentRound.setCompletedAt(now);
            }
            roundRepository.save(currentRound);

            int nextIdx = rounds.indexOf(rounds.stream()
                    .filter(r -> r.getId().equals(targetRound.getId()))
                    .findFirst().orElse(targetRound));
            if (nextIdx >= 0) {
                session.setCurrentRoundIndex(nextIdx);
            }
            targetRound.setStatus(RoundStatus.IN_PROGRESS);
            if (targetRound.getStartedAt() == null) {
                targetRound.setStartedAt(now);
            }
            roundRepository.save(targetRound);
            session.setStatus(InterviewStatus.IN_PROGRESS);

            roundCompletedPayload = Map.of(
                    "completedRoundOrder", currentRound.getRoundOrder(),
                    "completedRoundType", currentRound.getRoundType().name(),
                    "nextRoundIndex", session.getCurrentRoundIndex(),
                    "nextRoundType", targetRound.getRoundType().name()
            );
        }

        prepared.setQuestionStatus(QuestionStatus.PENDING);
        prepared.setDeliveredAt(now);
        questionRepository.save(prepared);
        session.setCurrentQuestionId(prepared.getId());
        session.setTurnSequence((session.getTurnSequence() == null ? 0 : session.getTurnSequence()) + 1);
        sessionRepository.save(session);

        InterviewQuestionResponse response = questionService.toResponse(prepared, targetRound, session);
        SessionEventSnapshot snapshot = snapshot(session);
        Map<String, Object> finalRoundPayload = roundCompletedPayload;
        afterCommit(() -> {
            if (finalRoundPayload != null) {
                publish(snapshot, "ROUND_COMPLETED", finalRoundPayload);
            }
            publish(snapshot, "NEXT_QUESTION_READY", response);
        });
    }

    private boolean canAskFollowUpLocked(
            InterviewSession session,
            InterviewRound round,
            InterviewQuestion root,
            int nextDepth,
            LocalDateTime now) {
        if (session.getStatus() != InterviewStatus.IN_PROGRESS) return false;
        if (session.isTimeExpired(now)) return false;
        if (round.getRoundType() == RoundType.CODING) return false;
        if (session.computeRemainingSeconds(now) < policyProperties.getMinRemainingSecondsForFollowUp()) return false;
        if (nextDepth > policyProperties.getMaxFollowUpDepth()) return false;
        if (root != null && questionRepository.countByParentQuestionId(root.getId()) >= policyProperties.getMaxFollowUpsPerPrimary()) {
            return false;
        }
        if (!questionRepository.findAllBySessionIdAndQuestionStatus(session.getId(), QuestionStatus.PENDING).isEmpty()) {
            return false;
        }

        InterviewPolicyProperties.DurationProfile profile = getConversationalProfileOrNull(session.getDurationMinutes());
        if (profile != null) {
            long totalFollowUps = questionRepository.countAllFollowUpsBySessionId(session.getId());
            long totalDelivered = questionRepository.countDeliveredBySessionId(session.getId());
            if (totalFollowUps >= profile.getMaxFollowUps() || totalDelivered >= profile.getMaxTotalQuestions()) {
                return false;
            }
        }
        return true;
    }

    private boolean canDeliverPreparedMainLocked(InterviewSession session, InterviewQuestion prepared, LocalDateTime now) {
        if (session.getStatus() != InterviewStatus.IN_PROGRESS && session.getStatus() != InterviewStatus.ROUND_TRANSITION) {
            return false;
        }
        if (session.isTimeExpired(now)) return false;

        InterviewRound targetRound = roundRepository.findByIdForUpdate(prepared.getRound().getId())
                .orElse(prepared.getRound());
        long deliveredInRound = questionRepository.countDeliveredPrimaryByRoundId(targetRound.getId());
        int targetCount = targetRound.getTargetQuestionCount() != null ? targetRound.getTargetQuestionCount() : 1;
        if (deliveredInRound >= targetCount) {
            return false;
        }

        if (targetRound.getRoundType() != RoundType.CODING) {
            InterviewPolicyProperties.DurationProfile profile = getConversationalProfileOrNull(session.getDurationMinutes());
            if (profile != null) {
                long totalPrimaries = questionRepository.countDeliveredPrimaryBySessionId(session.getId());
                long totalDelivered = questionRepository.countDeliveredBySessionId(session.getId());
                if (totalPrimaries >= profile.getPrimaryQuestions() || totalDelivered >= profile.getMaxTotalQuestions()) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Multi-task completion barrier across EVALUATION, FOLLOW_UP, MAIN_QUESTION_PREPARATION.
     * Ensures no PENDING question or READY follow-up remains, checks completion/expiry criteria,
     * marks rounds completed, and generates report atomically in the same locked transaction.
     */
    private boolean tryCompleteSessionIfReadyLocked(InterviewSession session, LocalDateTime now) {
        UUID sessionId = session.getId();
        if (session.getStatus() == InterviewStatus.REPORT_GENERATED) {
            return false;
        }
        if (session.getStatus() == InterviewStatus.COMPLETED) {
            return tryRecoverMissingReportLocked(session);
        }
        if (session.getStatus() == InterviewStatus.CANCELLED || session.getStatus() == InterviewStatus.FAILED) {
            return false;
        }

        if (session.isTimeExpired(now)) {
            markPendingSkippedAndDeleteReadyLocked(sessionId);
            cancelActiveTasksLocked(sessionId,
                    List.of(TaskType.FOLLOW_UP, TaskType.MAIN_QUESTION_PREPARATION),
                    "SESSION_EXPIRED",
                    "Interview duration expired.");
            return completeOrWaitForEvaluationsLocked(session, now);
        }

        // Wait until all async task branches (EVALUATION, FOLLOW_UP, MAIN_QUESTION_PREPARATION) have reached terminal state
        boolean anyActiveTasks = taskRepository.existsBySessionIdAndStatusIn(
                sessionId, List.of(TaskStatus.PENDING, TaskStatus.RUNNING));
        if (anyActiveTasks) {
            return false;
        }

        // Do not complete while a delivered question is still awaiting answer or follow-up was already staged
        if (!questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.PENDING).isEmpty()) {
            return false;
        }

        List<InterviewRound> rounds = roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId);
        if (!isCompletionTargetReached(session, rounds)) {
            return false;
        }

        // Clean up any leftover undelivered READY questions before completing
        deleteReadyQuestionsLocked(sessionId);

        for (InterviewRound round : rounds) {
            if (round.getStatus() == RoundStatus.IN_PROGRESS || round.getStatus() == RoundStatus.PENDING) {
                round.setStatus(RoundStatus.COMPLETED);
                if (round.getCompletedAt() == null) {
                    round.setCompletedAt(now);
                }
                roundRepository.save(round);
            }
        }

        session.setStatus(InterviewStatus.COMPLETED);
        session.setCompletedAt(now);
        session.setPausedAt(null);
        sessionRepository.save(session);

        reportGenerationService.generateReport(session);
        return true;
    }

    private boolean completeOrWaitForEvaluationsLocked(InterviewSession session, LocalDateTime now) {
        UUID sessionId = session.getId();
        boolean evaluationsPending = taskRepository.existsBySessionIdAndTaskTypeAndStatusIn(
                sessionId, TaskType.EVALUATION, List.of(TaskStatus.PENDING, TaskStatus.RUNNING));
        if (evaluationsPending) {
            if (session.getStatus() == InterviewStatus.IN_PROGRESS) {
                session.setStatus(InterviewStatus.ROUND_TRANSITION);
                sessionRepository.save(session);
            }
            return false;
        }

        List<InterviewRound> rounds = roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId);
        for (InterviewRound round : rounds) {
            if (round.getStatus() == RoundStatus.IN_PROGRESS || round.getStatus() == RoundStatus.PENDING) {
                round.setStatus(RoundStatus.COMPLETED);
                if (round.getCompletedAt() == null) {
                    round.setCompletedAt(now);
                }
                roundRepository.save(round);
            }
        }

        session.setStatus(InterviewStatus.COMPLETED);
        if (session.getCompletedAt() == null) {
            session.setCompletedAt(now);
        }
        session.setPausedAt(null);
        sessionRepository.save(session);

        reportGenerationService.generateReport(session);
        return true;
    }

    private boolean tryRecoverMissingReportLocked(InterviewSession session) {
        if (session.getStatus() != InterviewStatus.COMPLETED) {
            return false;
        }
        InterviewReport existing = reportRepository.findBySessionId(session.getId()).orElse(null);
        if (existing != null) {
            session.setStatus(InterviewStatus.REPORT_GENERATED);
            sessionRepository.save(session);
            SessionEventSnapshot snapshot = snapshot(session);
            afterCommit(() -> publishCompletion(snapshot));
            return true;
        }

        boolean evaluationsPending = taskRepository.existsBySessionIdAndTaskTypeAndStatusIn(
                session.getId(), TaskType.EVALUATION, List.of(TaskStatus.PENDING, TaskStatus.RUNNING));
        if (evaluationsPending) {
            return false;
        }

        reportGenerationService.generateReport(session);
        SessionEventSnapshot snapshot = snapshot(session);
        afterCommit(() -> publishCompletion(snapshot));
        return true;
    }

    private boolean isCompletionTargetReached(InterviewSession session, List<InterviewRound> rounds) {
        if (rounds == null || rounds.isEmpty()) return true;

        boolean allConversational = rounds.stream().allMatch(r -> r.getRoundType() != RoundType.CODING);
        if (allConversational) {
            InterviewPolicyProperties.DurationProfile profile = getConversationalProfileOrNull(session.getDurationMinutes());
            if (profile != null) {
                long deliveredPrimaries = questionRepository.countDeliveredPrimaryBySessionId(session.getId());
                long deliveredTotal = questionRepository.countDeliveredBySessionId(session.getId());
                if (deliveredPrimaries >= profile.getPrimaryQuestions() || deliveredTotal >= profile.getMaxTotalQuestions()) {
                    return true;
                }
            }
        }

        return rounds.stream().allMatch(r -> {
            int completed = r.getCompletedQuestionCount() != null ? r.getCompletedQuestionCount() : 0;
            int target = r.getTargetQuestionCount() != null ? r.getTargetQuestionCount() : 1;
            return completed >= target;
        });
    }

    private void markPendingSkippedAndDeleteReadyLocked(UUID sessionId) {
        List<InterviewQuestion> pendingQuestions = questionRepository
                .findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.PENDING);
        for (InterviewQuestion pending : pendingQuestions) {
            pending.setQuestionStatus(QuestionStatus.SKIPPED);
            questionRepository.save(pending);
        }
        deleteReadyQuestionsLocked(sessionId);
    }

    private void deleteReadyQuestionsLocked(UUID sessionId) {
        List<InterviewQuestion> readyQuestions = questionRepository
                .findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.READY);
        if (!readyQuestions.isEmpty()) {
            questionRepository.deleteAll(readyQuestions);
        }
    }

    private void deletePreparedQuestionForRootLocked(UUID rootQuestionId) {
        if (rootQuestionId == null) return;
        questionRepository.findFirstByPreparedForQuestionIdAndQuestionStatusOrderByQuestionOrderAsc(
                rootQuestionId, QuestionStatus.READY).ifPresent(questionRepository::delete);
    }

    private void cancelActiveTasksLocked(UUID sessionId, List<TaskType> taskTypes, String code, String message) {
        List<AsyncInterviewTask> activeTasks = taskRepository.findAllBySessionIdAndStatusIn(
                sessionId, List.of(TaskStatus.PENDING, TaskStatus.RUNNING));
        LocalDateTime now = LocalDateTime.now();
        for (AsyncInterviewTask task : activeTasks) {
            if (taskTypes.contains(task.getTaskType())) {
                AsyncInterviewTask locked = taskRepository.findByIdForUpdate(task.getId()).orElse(task);
                if (locked.getStatus() == TaskStatus.PENDING || locked.getStatus() == TaskStatus.RUNNING) {
                    locked.setStatus(TaskStatus.FAILED);
                    locked.setCompletedAt(now);
                    locked.setLastErrorCode(code);
                    locked.setLastErrorMessage(safeMessage(message));
                    taskRepository.save(locked);
                }
            }
        }
    }

    private void markTaskTerminalInLockedTx(UUID taskId, TaskStatus targetStatus, String code, String message) {
        if (taskId == null) return;
        AsyncInterviewTask task = taskRepository.findByIdForUpdate(taskId)
                .or(() -> taskRepository.findById(taskId))
                .orElse(null);
        if (task == null) return;
        if (task.getStatus() == TaskStatus.COMPLETED
                || task.getStatus() == TaskStatus.FAILED
                || task.getStatus() == TaskStatus.TIMED_OUT) {
            return;
        }
        task.setStatus(targetStatus);
        task.setCompletedAt(LocalDateTime.now());
        if (code != null) {
            task.setLastErrorCode(code);
        }
        if (message != null) {
            task.setLastErrorMessage(safeMessage(message));
        }
        taskRepository.save(task);
    }

    private InterviewSession lockSessionOrNull(UUID sessionId, UUID questionId) {
        UUID resolvedSessionId = sessionId != null ? sessionId : resolveSessionIdFromQuestion(questionId);
        if (resolvedSessionId == null) return null;
        return sessionRepository.findByIdForUpdate(resolvedSessionId)
                .or(() -> sessionRepository.findById(resolvedSessionId))
                .orElse(null);
    }

    private UUID resolveSessionIdFromQuestion(UUID questionId) {
        if (questionId == null) return null;
        return questionRepository.findById(questionId)
                .map(q -> q.getRound() != null && q.getRound().getSession() != null
                        ? q.getRound().getSession().getId() : null)
                .orElse(null);
    }

    private InterviewPolicyProperties.DurationProfile getConversationalProfileOrNull(Integer durationMinutes) {
        if (durationMinutes == null) return null;
        return policyProperties.getConversationalProfiles().get(durationMinutes);
    }

    private boolean isTerminalSessionStatus(InterviewStatus status) {
        return status == InterviewStatus.COMPLETED
                || status == InterviewStatus.REPORT_GENERATED
                || status == InterviewStatus.CANCELLED
                || status == InterviewStatus.FAILED;
    }

    private Map<String, Object> buildEvaluationPayload(UUID answerId, UUID questionId, AnswerEvaluation evaluation) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("answerId", answerId);
        payload.put("questionId", questionId);
        payload.put("score", evaluation.getScore());
        payload.put("technicalAccuracy", evaluation.getTechnicalAccuracy());
        payload.put("completeness", evaluation.getCompleteness());
        payload.put("clarity", evaluation.getClarity());
        payload.put("problemSolving", evaluation.getProblemSolving());
        payload.put("feedback", evaluation.getFeedback());
        payload.put("strengths", evaluation.getStrengths());
        payload.put("improvements", evaluation.getImprovements());
        payload.put("suggestedIdealAnswer", evaluation.getSuggestedIdealAnswer());
        return payload;
    }

    private SessionEventSnapshot snapshot(InterviewSession session) {
        return new SessionEventSnapshot(
                session.getId(),
                session.getUserId(),
                session.getTurnSequence() != null ? session.getTurnSequence() : 0);
    }

    private void publishCompletion(SessionEventSnapshot snapshot) {
        publish(snapshot, "INTERVIEW_COMPLETED", Map.of("sessionId", snapshot.sessionId()));
        publish(snapshot, "REPORT_READY", Map.of("sessionId", snapshot.sessionId()));
    }

    private void publish(SessionEventSnapshot snapshot, String eventType, Object payload) {
        if (snapshot == null) return;
        try {
            InterviewEvent event = InterviewEvent.of(eventType, snapshot.sessionId(), snapshot.turnSequence(), payload);
            messagingTemplate.convertAndSendToUser(snapshot.userId().toString(), USER_DESTINATION, event);
        } catch (Exception ex) {
            log.warn("Unable to publish {} for session {}: {}", eventType, snapshot.sessionId(), ex.getMessage());
        }
    }

    private void publishError(SessionEventSnapshot snapshot, UUID questionId, String code, String message) {
        if (snapshot == null) return;
        try {
            Instant now = Instant.now();
            InterviewEvent event = new InterviewEvent(
                    UUID.randomUUID().toString(),
                    "INTERVIEW_ERROR",
                    "INTERVIEW_ERROR",
                    null,
                    snapshot.sessionId(),
                    snapshot.turnSequence(),
                    now,
                    now,
                    questionId != null ? Map.of("questionId", questionId) : null,
                    code,
                    safeMessage(message));
            messagingTemplate.convertAndSendToUser(snapshot.userId().toString(), USER_DESTINATION, event);
        } catch (Exception ex) {
            log.warn("Unable to publish INTERVIEW_ERROR for session {}: {}", snapshot.sessionId(), ex.getMessage());
        }
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private String safeMessage(String message) {
        if (message == null || message.isBlank()) return "An asynchronous interview operation failed.";
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    private record SessionEventSnapshot(UUID sessionId, UUID userId, int turnSequence) {}
}
