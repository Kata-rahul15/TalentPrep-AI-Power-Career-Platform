package com.talentprep.interview.agent;

import com.talentprep.interview.agent.dto.ConversationTurn;
import com.talentprep.interview.agent.dto.FollowUpDecisionResponse;
import com.talentprep.interview.billing.InterviewAiUsageContext;
import com.talentprep.interview.config.InterviewPolicyProperties;
import com.talentprep.interview.context.dto.CandidateContext;
import com.talentprep.interview.entity.InterviewQuestion;
import com.talentprep.interview.entity.InterviewRound;
import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.DifficultyLevel;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.entity.enums.QuestionStatus;
import com.talentprep.interview.entity.enums.RoundType;
import com.talentprep.interview.repository.InterviewQuestionRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
import com.talentprep.interview.session.AsyncInterviewTaskStateService;
import com.talentprep.interview.session.QuestionFlowCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
public class FollowUpDecisionWorker {

    private static final Logger log = LoggerFactory.getLogger(FollowUpDecisionWorker.class);

    private final FollowUpGenerationService followUpService;
    private final InterviewQuestionRepository questionRepository;
    private final InterviewSessionRepository sessionRepository;
    private final AsyncInterviewTaskStateService taskStateService;
    private final QuestionFlowCoordinator coordinator;
    private final InterviewPolicyProperties policyProperties;
    private final TransactionTemplate transactionTemplate;
    private String chatModelName = "qwen/qwen3.8-27b";

    public FollowUpDecisionWorker(
            FollowUpGenerationService followUpService,
            InterviewQuestionRepository questionRepository,
            InterviewSessionRepository sessionRepository,
            AsyncInterviewTaskStateService taskStateService,
            QuestionFlowCoordinator coordinator,
            InterviewPolicyProperties policyProperties,
            PlatformTransactionManager transactionManager) {
        this.followUpService = followUpService;
        this.questionRepository = questionRepository;
        this.sessionRepository = sessionRepository;
        this.taskStateService = taskStateService;
        this.coordinator = coordinator;
        this.policyProperties = policyProperties != null ? policyProperties : new InterviewPolicyProperties();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Value("${spring.ai.openai.chat.options.model:qwen/qwen3.8-27b}")
    public void setChatModelName(String chatModelName) {
        this.chatModelName = chatModelName;
    }

    private record FollowUpWorkContext(
            UUID userId,
            UUID sessionId,
            UUID roundId,
            UUID rootId,
            RoundType roundType,
            String questionText,
            String questionCategory,
            String difficulty,
            String expectedAnswer,
            int depth,
            int followUpCountForParent,
            long liveRemainingSeconds,
            int sessionFollowUpsUsed,
            int maxSessionFollowUps,
            int sessionDeliveredQuestions,
            int maxSessionTotalQuestions,
            boolean sessionInactiveOrExpired,
            UUID existingFollowUpId,
            QuestionStatus existingFollowUpStatus
    ) {}

    @Async("followUpExecutor")
    public void processFollowUpAsync(
            UUID taskId,
            UUID answerId,
            UUID questionId,
            String answerText,
            CandidateContext context,
            List<ConversationTurn> history,
            long remainingSeconds,
            DifficultyLevel difficulty) {

        UUID sessionId = null;
        UUID rootId = null;
        try {
            if (!taskStateService.markRunningIfRunnable(taskId)) {
                log.info("Skipping follow-up task {} because it is already terminal", taskId);
                return;
            }

            // Phase 1: Short unlocked snapshot read before LLM call
            FollowUpWorkContext ctx = transactionTemplate.execute(status -> {
                InterviewQuestion current = questionRepository.findById(questionId)
                        .orElseThrow(() -> new IllegalArgumentException("Question not found: " + questionId));
                InterviewRound round = current.getRound();
                InterviewSession session = sessionRepository.findById(round.getSession().getId())
                        .orElseThrow(() -> new IllegalArgumentException("Session not found for question: " + questionId));

                UUID resolvedRootId = current.getParentQuestionId() != null
                        ? current.getParentQuestionId() : current.getId();

                InterviewQuestion alreadyGenerated = questionRepository.findByTriggeringAnswerId(answerId).orElse(null);
                LocalDateTime now = LocalDateTime.now();
                boolean inactive = session.getStatus() != InterviewStatus.IN_PROGRESS
                        || session.isTimeExpired(now);

                int followUpCountForParent = questionRepository.countByParentQuestionId(resolvedRootId);
                int sessionFollowUps = (int) questionRepository.countAllFollowUpsBySessionId(session.getId());
                int sessionDelivered = (int) questionRepository.countDeliveredBySessionId(session.getId());

                InterviewPolicyProperties.DurationProfile profile = session.getDurationMinutes() != null
                        ? policyProperties.getConversationalProfiles().get(session.getDurationMinutes())
                        : null;
                int maxFollowUps = profile != null ? profile.getMaxFollowUps() : Integer.MAX_VALUE;
                int maxTotal = profile != null ? profile.getMaxTotalQuestions() : Integer.MAX_VALUE;

                String expected = null;
                if (current.getAnswer() != null && current.getAnswer().getEvaluation() != null) {
                    expected = current.getAnswer().getEvaluation().getSuggestedIdealAnswer();
                }

                return new FollowUpWorkContext(
                        session.getUserId(),
                        session.getId(),
                        round.getId(),
                        resolvedRootId,
                        round.getRoundType(),
                        current.getQuestionText(),
                        current.getQuestionCategory(),
                        current.getDifficulty(),
                        expected,
                        current.getDepth() == null ? 0 : current.getDepth(),
                        followUpCountForParent,
                        session.computeRemainingSeconds(now),
                        sessionFollowUps,
                        maxFollowUps,
                        sessionDelivered,
                        maxTotal,
                        inactive,
                        alreadyGenerated != null ? alreadyGenerated.getId() : null,
                        alreadyGenerated != null ? alreadyGenerated.getQuestionStatus() : null
                );
            });

            if (ctx == null) return;
            sessionId = ctx.sessionId();
            rootId = ctx.rootId();

            if (ctx.existingFollowUpId() != null) {
                if (ctx.existingFollowUpStatus() == QuestionStatus.READY) {
                    coordinator.deliverFollowUp(ctx.existingFollowUpId());
                }
                taskStateService.markCompleted(taskId);
                return;
            }

            if (ctx.sessionInactiveOrExpired()) {
                coordinator.resolveMoveOn(taskId, sessionId, rootId);
                return;
            }

            // Phase 2: Call Spring AI (or fast-path policy check) with ZERO DB locks held
            UUID finalSessionId = sessionId;
            FollowUpDecisionResponse decision = InterviewAiUsageContext.supplyWith(
                    ctx.userId(),
                    finalSessionId,
                    answerId,
                    questionId,
                    taskId,
                    "AI_INTERVIEW",
                    "FOLLOW_UP_DECISION",
                    "GROQ",
                    chatModelName,
                    () -> followUpService.decideFollowUp(
                            ctx.roundType(), ctx.questionText(), answerText, ctx.expectedAnswer(),
                            context, history, ctx.depth(), ctx.followUpCountForParent(),
                            ctx.liveRemainingSeconds(), difficulty,
                            ctx.sessionFollowUpsUsed(), ctx.maxSessionFollowUps(),
                            ctx.sessionDeliveredQuestions(), ctx.maxSessionTotalQuestions())
            );

            String selected = decision == null || decision.getDecision() == null
                    ? "MOVE_ON" : decision.getDecision().trim().toUpperCase();
            if ("CLARIFY".equals(selected)) selected = "ASK_FOLLOW_UP";

            // Phase 3: Short locked persistence + completion/delivery
            if ("ASK_FOLLOW_UP".equals(selected)
                    && decision.getQuestion() != null
                    && !decision.getQuestion().isBlank()) {
                coordinator.persistAndDeliverFollowUp(
                        taskId, sessionId, ctx.roundId(), rootId, answerId,
                        ctx.questionCategory(), ctx.difficulty(), ctx.depth() + 1,
                        decision.getTopic(), decision.getQuestion());
            } else {
                coordinator.resolveMoveOn(taskId, sessionId, rootId);
            }
        } catch (Exception ex) {
            log.error("Follow-up decision worker failed for task {} / question {}", taskId, questionId, ex);
            taskStateService.markFailed(taskId, ex);
            try {
                if (sessionId != null && rootId != null) {
                    coordinator.resolveMoveOn(null, sessionId, rootId);
                } else {
                    InterviewQuestion current = questionRepository.findById(questionId).orElse(null);
                    if (current != null) {
                        UUID resolvedRootId = current.getParentQuestionId() != null
                                ? current.getParentQuestionId() : current.getId();
                        coordinator.resolveRootDecision(resolvedRootId, "MOVE_ON");
                    }
                }
            } catch (Exception recoveryEx) {
                log.error("Unable to recover interview flow after follow-up failure for {}", questionId, recoveryEx);
                coordinator.publishError(questionId, "FOLLOW_UP_FAILED", recoveryEx.getMessage());
            }
        }
    }
}
