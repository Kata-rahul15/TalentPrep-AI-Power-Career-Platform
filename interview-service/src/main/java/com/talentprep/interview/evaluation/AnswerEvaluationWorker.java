package com.talentprep.interview.evaluation;

import com.talentprep.interview.agent.dto.ConversationTurn;
import com.talentprep.interview.context.dto.CandidateContext;
import com.talentprep.interview.entity.AnswerEvaluation;
import com.talentprep.interview.entity.InterviewAnswer;
import com.talentprep.interview.repository.InterviewAnswerRepository;
import com.talentprep.interview.session.AsyncInterviewTaskStateService;
import com.talentprep.interview.session.QuestionFlowCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

@Component
public class AnswerEvaluationWorker {

    private static final Logger log = LoggerFactory.getLogger(AnswerEvaluationWorker.class);

    private final AnswerEvaluationService evaluationService;
    private final InterviewAnswerRepository answerRepository;
    private final AsyncInterviewTaskStateService taskStateService;
    private final QuestionFlowCoordinator coordinator;
    private final TransactionTemplate transactionTemplate;

    public AnswerEvaluationWorker(
            AnswerEvaluationService evaluationService,
            InterviewAnswerRepository answerRepository,
            AsyncInterviewTaskStateService taskStateService,
            QuestionFlowCoordinator coordinator,
            org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.evaluationService = evaluationService;
        this.answerRepository = answerRepository;
        this.taskStateService = taskStateService;
        this.coordinator = coordinator;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    private record EvaluationContextSnapshot(UUID sessionId, UUID questionId, InterviewAnswer answer) {}

    @Async("evaluationExecutor")
    public void processEvaluationAsync(
            UUID taskId,
            UUID answerId,
            CandidateContext context,
            List<ConversationTurn> history) {

        log.info("Starting asynchronous answer evaluation: taskId={}, answerId={}", taskId, answerId);
        UUID sessionId = null;
        UUID questionId = null;

        try {
            if (!taskStateService.markRunningIfRunnable(taskId)) {
                log.info("Skipping evaluation task {} because it is already terminal", taskId);
                return;
            }

            // Read answer + ids in short read tx; never hold DB locks during AI evaluation
            EvaluationContextSnapshot snap = transactionTemplate.execute(status -> {
                InterviewAnswer answer = answerRepository.findById(answerId)
                        .orElseThrow(() -> new IllegalArgumentException("Answer not found: " + answerId));
                UUID qId = answer.getQuestion().getId();
                UUID sId = answer.getQuestion().getRound().getSession().getId();
                return new EvaluationContextSnapshot(sId, qId, answer);
            });
            if (snap == null) return;
            sessionId = snap.sessionId();
            questionId = snap.questionId();

            // Execute AI evaluation outside DB lock
            AnswerEvaluation evaluation = evaluationService.evaluateAndSave(snap.answer(), context, history, taskId);

            transactionTemplate.executeWithoutResult(status -> {
                InterviewAnswer managedAnswer = answerRepository.findById(answerId)
                        .orElseThrow(() -> new IllegalArgumentException("Answer not found: " + answerId));
                managedAnswer.setEvaluationStatus("COMPLETED");
                answerRepository.save(managedAnswer);
            });

            // Now that evaluation is committed, complete task + check completion barrier under canonical lock order
            coordinator.onEvaluationCompleted(taskId, sessionId, answerId, questionId);
            log.info("Successfully completed asynchronous evaluation: taskId={}, answerId={}", taskId, answerId);
        } catch (Exception ex) {
            log.error("Failed asynchronous answer evaluation: taskId={}, answerId={}", taskId, answerId, ex);
            if (sessionId == null || questionId == null) {
                try {
                    EvaluationContextSnapshot fallback = transactionTemplate.execute(status ->
                            answerRepository.findById(answerId)
                                    .map(a -> new EvaluationContextSnapshot(
                                            a.getQuestion().getRound().getSession().getId(),
                                            a.getQuestion().getId(),
                                            a))
                                    .orElse(null));
                    if (fallback != null) {
                        sessionId = fallback.sessionId();
                        questionId = fallback.questionId();
                    }
                } catch (Exception ignored) {
                    // Best-effort ID lookup for failure recovery
                }
            }
            if (sessionId != null) {
                coordinator.onEvaluationFailed(taskId, sessionId, questionId, "ANSWER_EVALUATION_FAILED", ex.getMessage());
            } else {
                taskStateService.markFailed(taskId, ex);
                coordinator.publishError(questionId, "ANSWER_EVALUATION_FAILED", ex.getMessage());
            }
        }
    }
}
