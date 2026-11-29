package com.talentprep.interview.session;

import com.talentprep.interview.config.InterviewPolicyProperties;
import com.talentprep.interview.entity.AnswerEvaluation;
import com.talentprep.interview.entity.AsyncInterviewTask;
import com.talentprep.interview.entity.InterviewAnswer;
import com.talentprep.interview.entity.InterviewQuestion;
import com.talentprep.interview.entity.InterviewReport;
import com.talentprep.interview.entity.InterviewRound;
import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.DifficultyLevel;
import com.talentprep.interview.entity.enums.InterviewMode;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class QuestionFlowCoordinatorTest {

    private InterviewQuestionRepository questionRepository;
    private InterviewSessionRepository sessionRepository;
    private InterviewRoundRepository roundRepository;
    private AsyncInterviewTaskRepository taskRepository;
    private InterviewReportRepository reportRepository;
    private InterviewQuestionService questionService;
    private ReportGenerationService reportGenerationService;
    private InterviewPolicyProperties policyProperties;
    private SimpMessagingTemplate messagingTemplate;
    private QuestionFlowCoordinator coordinator;

    @BeforeEach
    void setUp() {
        questionRepository = Mockito.mock(InterviewQuestionRepository.class);
        sessionRepository = Mockito.mock(InterviewSessionRepository.class);
        roundRepository = Mockito.mock(InterviewRoundRepository.class);
        taskRepository = Mockito.mock(AsyncInterviewTaskRepository.class);
        reportRepository = Mockito.mock(InterviewReportRepository.class);
        questionService = Mockito.mock(InterviewQuestionService.class);
        reportGenerationService = Mockito.mock(ReportGenerationService.class);
        policyProperties = new InterviewPolicyProperties();
        messagingTemplate = Mockito.mock(SimpMessagingTemplate.class);

        coordinator = new QuestionFlowCoordinator(
                questionRepository,
                sessionRepository,
                roundRepository,
                taskRepository,
                reportRepository,
                questionService,
                reportGenerationService,
                policyProperties,
                messagingTemplate
        );
    }

    @Test
    @DisplayName("Completion barrier waits while MAIN_QUESTION_PREPARATION or FOLLOW_UP tasks are still active")
    void testCompletionBarrierWaitsForAllTaskTypes() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID answerId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID evalTaskId = UUID.randomUUID();

        InterviewSession session = InterviewSession.builder()
                .id(sessionId)
                .userId(userId)
                .status(InterviewStatus.IN_PROGRESS)
                .durationMinutes(15)
                .startedAt(LocalDateTime.now().minusMinutes(5))
                .build();

        InterviewRound round = InterviewRound.builder()
                .id(UUID.randomUUID())
                .session(session)
                .roundOrder(1)
                .roundType(RoundType.TECHNICAL)
                .status(RoundStatus.IN_PROGRESS)
                .targetQuestionCount(3)
                .completedQuestionCount(3)
                .build();

        InterviewAnswer answer = InterviewAnswer.builder()
                .id(answerId)
                .evaluation(AnswerEvaluation.builder().score(85).feedback("Solid").build())
                .build();

        InterviewQuestion question = InterviewQuestion.builder()
                .id(questionId)
                .round(round)
                .questionStatus(QuestionStatus.ANSWERED)
                .answer(answer)
                .build();

        AsyncInterviewTask evalTask = AsyncInterviewTask.builder()
                .id(evalTaskId)
                .sessionId(sessionId)
                .taskType(TaskType.EVALUATION)
                .status(TaskStatus.RUNNING)
                .build();

        when(sessionRepository.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(questionRepository.findByIdForUpdate(questionId)).thenReturn(Optional.of(question));
        when(taskRepository.findByIdForUpdate(evalTaskId)).thenReturn(Optional.of(evalTask));
        when(taskRepository.existsBySessionIdAndStatusIn(eq(sessionId), anyList())).thenReturn(true);

        coordinator.onEvaluationCompleted(evalTaskId, sessionId, answerId, questionId);

        assertEquals(TaskStatus.COMPLETED, evalTask.getStatus());
        assertEquals(InterviewStatus.IN_PROGRESS, session.getStatus());
        verify(reportGenerationService, never()).generateReport(any());
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "ANSWER_EVALUATED".equals(e.eventType())));
    }

    @Test
    @DisplayName("Completion barrier completes session, generates report, and publishes INTERVIEW_COMPLETED once all tasks finish")
    void testCompletionBarrierCompletesOnFinalTask() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID answerId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID evalTaskId = UUID.randomUUID();

        InterviewSession session = InterviewSession.builder()
                .id(sessionId)
                .userId(userId)
                .status(InterviewStatus.IN_PROGRESS)
                .durationMinutes(15)
                .startedAt(LocalDateTime.now().minusMinutes(5))
                .build();

        InterviewRound round = InterviewRound.builder()
                .id(UUID.randomUUID())
                .session(session)
                .roundOrder(1)
                .roundType(RoundType.TECHNICAL)
                .status(RoundStatus.IN_PROGRESS)
                .targetQuestionCount(3)
                .completedQuestionCount(3)
                .build();

        InterviewAnswer answer = InterviewAnswer.builder()
                .id(answerId)
                .evaluation(AnswerEvaluation.builder().score(90).feedback("Great").build())
                .build();

        InterviewQuestion question = InterviewQuestion.builder()
                .id(questionId)
                .round(round)
                .questionStatus(QuestionStatus.ANSWERED)
                .answer(answer)
                .build();

        AsyncInterviewTask evalTask = AsyncInterviewTask.builder()
                .id(evalTaskId)
                .sessionId(sessionId)
                .taskType(TaskType.EVALUATION)
                .status(TaskStatus.RUNNING)
                .build();

        when(sessionRepository.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(questionRepository.findByIdForUpdate(questionId)).thenReturn(Optional.of(question));
        when(taskRepository.findByIdForUpdate(evalTaskId)).thenReturn(Optional.of(evalTask));
        when(taskRepository.existsBySessionIdAndStatusIn(eq(sessionId), anyList())).thenReturn(false);
        when(questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.PENDING)).thenReturn(List.of());
        when(questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.READY)).thenReturn(List.of());
        when(roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId)).thenReturn(List.of(round));
        when(questionRepository.countDeliveredPrimaryBySessionId(sessionId)).thenReturn(3L);
        when(questionRepository.countDeliveredBySessionId(sessionId)).thenReturn(3L);

        coordinator.onEvaluationCompleted(evalTaskId, sessionId, answerId, questionId);

        assertEquals(InterviewStatus.COMPLETED, session.getStatus());
        assertEquals(RoundStatus.COMPLETED, round.getStatus());
        verify(reportGenerationService).generateReport(session);
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "ANSWER_EVALUATED".equals(e.eventType())));
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "INTERVIEW_COMPLETED".equals(e.eventType())));
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "REPORT_READY".equals(e.eventType())));
    }

    @Test
    @DisplayName("Server-side expiry marks unanswered PENDING questions SKIPPED, deletes READY questions, and preserves ANSWERED")
    void testExpiryHandlesPendingReadyAndAnsweredSafely() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        InterviewSession session = InterviewSession.builder()
                .id(sessionId)
                .userId(userId)
                .status(InterviewStatus.IN_PROGRESS)
                .mode(InterviewMode.VOICE)
                .difficulty(DifficultyLevel.MEDIUM)
                .durationMinutes(15)
                .startedAt(LocalDateTime.now().minusMinutes(16))
                .totalPausedSeconds(0L)
                .build();

        InterviewRound round = InterviewRound.builder()
                .id(UUID.randomUUID())
                .session(session)
                .roundOrder(1)
                .roundType(RoundType.TECHNICAL)
                .status(RoundStatus.IN_PROGRESS)
                .targetQuestionCount(3)
                .completedQuestionCount(1)
                .build();

        InterviewQuestion pendingQuestion = InterviewQuestion.builder()
                .id(UUID.randomUUID())
                .round(round)
                .questionStatus(QuestionStatus.PENDING)
                .build();
        InterviewQuestion readyQuestion = InterviewQuestion.builder()
                .id(UUID.randomUUID())
                .round(round)
                .questionStatus(QuestionStatus.READY)
                .build();

        AsyncInterviewTask stalePrepTask = AsyncInterviewTask.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .taskType(TaskType.MAIN_QUESTION_PREPARATION)
                .status(TaskStatus.PENDING)
                .build();

        when(sessionRepository.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.PENDING))
                .thenReturn(List.of(pendingQuestion));
        when(questionRepository.findAllBySessionIdAndQuestionStatus(sessionId, QuestionStatus.READY))
                .thenReturn(List.of(readyQuestion));
        when(taskRepository.findAllBySessionIdAndStatusIn(eq(sessionId), anyList()))
                .thenReturn(List.of(stalePrepTask));
        when(taskRepository.findByIdForUpdate(stalePrepTask.getId())).thenReturn(Optional.of(stalePrepTask));
        when(taskRepository.existsBySessionIdAndTaskTypeAndStatusIn(eq(sessionId), eq(TaskType.EVALUATION), anyList()))
                .thenReturn(false);
        when(roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId)).thenReturn(List.of(round));

        boolean expired = coordinator.expireSessionIfElapsed(sessionId);

        assertTrue(expired);
        assertEquals(QuestionStatus.SKIPPED, pendingQuestion.getQuestionStatus());
        verify(questionRepository).deleteAll(List.of(readyQuestion));
        assertEquals(TaskStatus.FAILED, stalePrepTask.getStatus());
        assertEquals("SESSION_EXPIRED", stalePrepTask.getLastErrorCode());
        assertEquals(RoundStatus.COMPLETED, round.getStatus());
        verify(reportGenerationService).generateReport(session);
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "INTERVIEW_COMPLETED".equals(e.eventType())));
    }

    @Test
    @DisplayName("COMPLETED session missing report is recovered rather than exited early")
    void testRecoverMissingReportForCompletedSession() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        InterviewSession completedWithoutReport = InterviewSession.builder()
                .id(sessionId)
                .userId(userId)
                .status(InterviewStatus.COMPLETED)
                .durationMinutes(15)
                .build();

        when(sessionRepository.findByIdForUpdate(sessionId)).thenReturn(Optional.of(completedWithoutReport));
        when(reportRepository.findBySessionId(sessionId)).thenReturn(Optional.empty());
        when(taskRepository.existsBySessionIdAndTaskTypeAndStatusIn(eq(sessionId), eq(TaskType.EVALUATION), anyList()))
                .thenReturn(false);
        when(reportGenerationService.generateReport(completedWithoutReport))
                .thenReturn(InterviewReport.builder().id(UUID.randomUUID()).session(completedWithoutReport).build());

        boolean recovered = coordinator.expireSessionIfElapsed(sessionId);

        assertTrue(recovered);
        verify(reportGenerationService).generateReport(completedWithoutReport);
        verify(messagingTemplate).convertAndSendToUser(eq(userId.toString()), eq("/queue/interviews/events"),
                argThat((InterviewEvent e) -> "REPORT_READY".equals(e.eventType())));
    }
}
