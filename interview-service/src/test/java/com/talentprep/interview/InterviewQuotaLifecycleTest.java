package com.talentprep.interview;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talentprep.interview.agent.FollowUpDecisionWorker;
import com.talentprep.interview.agent.InterviewAgent;
import com.talentprep.interview.agent.dto.AgentQuestionResponse;
import com.talentprep.interview.billing.InterviewBillingProperties;
import com.talentprep.interview.billing.InterviewPaymentClient;
import com.talentprep.interview.coding.CodeExecutionService;
import com.talentprep.interview.coding.service.CodingProblemBankService;
import com.talentprep.interview.coding.service.CodingSubmissionService;
import com.talentprep.interview.config.InterviewPolicyProperties;
import com.talentprep.interview.context.CandidateContextService;
import com.talentprep.interview.context.dto.CandidateContext;
import com.talentprep.interview.dto.request.CreateInterviewRequest;
import com.talentprep.interview.dto.response.CandidateSetupDetailsResponse;
import com.talentprep.interview.dto.response.InterviewSessionResponse;
import com.talentprep.interview.entity.*;
import com.talentprep.interview.entity.enums.*;
import com.talentprep.interview.evaluation.AnswerEvaluationService;
import com.talentprep.interview.evaluation.AnswerEvaluationWorker;
import com.talentprep.interview.evaluation.ReportGenerationService;
import com.talentprep.interview.exception.QuotaExceededException;
import com.talentprep.interview.exception.QuotaServiceUnavailableException;
import com.talentprep.interview.exception.ResumeIntegrationException;
import com.talentprep.interview.repository.*;
import com.talentprep.interview.session.*;
import com.talentprep.interview.usage.EntitlementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InterviewQuotaLifecycleTest {

    private InterviewSessionRepository sessionRepository;
    private InterviewRoundRepository roundRepository;
    private InterviewQuestionRepository questionRepository;
    private InterviewAnswerRepository answerRepository;
    private CandidateContextSnapshotRepository snapshotRepository;
    private CandidateContextService candidateContextService;
    private InterviewUsageRepository usageRepository;
    private InterviewPaymentClient paymentClient;
    private EntitlementService entitlementService;
    private InterviewAgent interviewAgent;
    private AnswerEvaluationService evaluationService;
    private InterviewQuestionService questionService;
    private InterviewAnswerService answerService;
    private InterviewSessionService sessionService;
    private InterviewSessionLifecycleService lifecycleService;
    private QuestionFlowCoordinator flowCoordinator;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(InterviewSessionRepository.class);
        roundRepository = mock(InterviewRoundRepository.class);
        questionRepository = mock(InterviewQuestionRepository.class);
        answerRepository = mock(InterviewAnswerRepository.class);
        snapshotRepository = mock(CandidateContextSnapshotRepository.class);
        candidateContextService = mock(CandidateContextService.class);
        usageRepository = mock(InterviewUsageRepository.class);
        paymentClient = mock(InterviewPaymentClient.class);
        when(paymentClient.isRemoteQuotaEnabled()).thenReturn(true);

        entitlementService = new EntitlementService(usageRepository, 3, 10, true);
        entitlementService.setPaymentClient(paymentClient);

        interviewAgent = mock(InterviewAgent.class);
        evaluationService = mock(AnswerEvaluationService.class);
        questionService = new InterviewQuestionService(
                questionRepository, interviewAgent, roundRepository, mock(CodingProblemBankService.class));
        answerService = new InterviewAnswerService(
                answerRepository, questionRepository, evaluationService, mock(AsyncInterviewTaskRepository.class));
        flowCoordinator = mock(QuestionFlowCoordinator.class);
        objectMapper = new ObjectMapper();

        sessionService = new InterviewSessionService(
                sessionRepository, roundRepository, questionRepository, snapshotRepository,
                candidateContextService, entitlementService, questionService, answerService,
                mock(ReportGenerationService.class), mock(CodeExecutionService.class),
                mock(CodingSubmissionService.class), objectMapper,
                mock(AnswerEvaluationWorker.class), mock(FollowUpDecisionWorker.class),
                mock(QuestionPreparationWorker.class), flowCoordinator,
                mock(SimpMessagingTemplate.class), mock(AsyncInterviewTaskRepository.class),
                new InterviewPolicyProperties());

        lifecycleService = new InterviewSessionLifecycleService(
                sessionRepository, sessionService, mock(ReportGenerationService.class),
                flowCoordinator, mock(InterviewReportRepository.class));
        lifecycleService.setEntitlementService(entitlementService);
    }

    @Test
    void setupReadsAuthoritativeRemainingQuotaFromPaymentService() {
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();
        CandidateContext ctx = CandidateContext.builder()
                .userId(userId).resumeId(resumeId).resumeAvailable(true)
                .candidateName("Alex").targetRole("Backend Engineer")
                .skills(List.of("Java")).projects(List.of()).experience(List.of()).build();
        when(candidateContextService.buildContext(resumeId, userId)).thenReturn(ctx);
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        when(paymentClient.fetchEntitlement(userId)).thenReturn(Map.of(
                "planCode", "PRO",
                "quotas", List.of(
                        Map.of("featureKey", "RESUME_UPLOAD", "remaining", 8),
                        Map.of("featureKey", "INTERVIEW_SESSION", "remaining", 7)
                )
        ));

        CandidateSetupDetailsResponse setup = sessionService.getSetupDetails(resumeId, userId);
        assertEquals("PRO", setup.getPlanType());
        assertEquals(7, setup.getAvailableSessionsRemaining());
        assertFalse(setup.isUnlimitedAccess());
    }

    @Test
    void createValidatesBeforeReservingAndReleasesOnPersistenceFailure() {
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();
        CreateInterviewRequest request = CreateInterviewRequest.builder()
                .resumeId(resumeId)
                .difficulty(DifficultyLevel.MEDIUM)
                .mode(InterviewMode.TEXT)
                .rounds(List.of(RoundType.TECHNICAL))
                .idempotencyKey("idem-create-1")
                .build();

        // Missing snapshot throws BEFORE calling Payment-Service reserve
        when(snapshotRepository.findFirstByUserIdAndResumeIdOrderByCreatedAtDesc(userId, resumeId))
                .thenReturn(Optional.empty());
        assertThrows(ResumeIntegrationException.class, () -> sessionService.createSession(request, userId));
        verify(paymentClient, never()).reserveInterviewQuota(any(), any());

        // Persistence failure after reservation releases remote reservation
        CandidateContext ctx = CandidateContext.builder()
                .userId(userId).resumeId(resumeId).candidateName("Alex").targetRole("Backend").build();
        CandidateContextSnapshot snap = CandidateContextSnapshot.builder()
                .id(UUID.randomUUID()).userId(userId).resumeId(resumeId).candidateName("Alex").targetRole("Backend")
                .contextData(objectMapper.convertValue(ctx, Map.class)).build();
        when(snapshotRepository.findFirstByUserIdAndResumeIdOrderByCreatedAtDesc(userId, resumeId))
                .thenReturn(Optional.of(snap));
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UUID resId = UUID.randomUUID();
        when(paymentClient.reserveInterviewQuota(userId, "interview-idem-create-1")).thenReturn(resId);
        when(sessionRepository.save(any())).thenThrow(new RuntimeException("DB outage"));

        assertThrows(RuntimeException.class, () -> sessionService.createSession(request, userId));
        verify(paymentClient, times(1)).releaseInterviewQuota(eq(resId), anyString());
    }

    @Test
    void oneInterviewConsumesOnceAcrossStartAndMultipleTurnsAndCancelReleases() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        CandidateContext ctx = CandidateContext.builder()
                .userId(userId).candidateName("Alex").targetRole("Backend").build();
        CandidateContextSnapshot snap = CandidateContextSnapshot.builder()
                .contextData(objectMapper.convertValue(ctx, Map.class)).build();

        InterviewSession session = InterviewSession.builder()
                .id(sessionId)
                .userId(userId)
                .status(InterviewStatus.CREATED)
                .difficulty(DifficultyLevel.MEDIUM)
                .mode(InterviewMode.TEXT)
                .snapshot(snap)
                .quotaReservationId(reservationId)
                .quotaStatus("RESERVED")
                .build();
        InterviewRound round = InterviewRound.builder()
                .id(UUID.randomUUID())
                .session(session)
                .roundOrder(1)
                .roundType(RoundType.TECHNICAL)
                .targetQuestionCount(3)
                .completedQuestionCount(0)
                .build();

        when(sessionRepository.findById(sessionId)).thenReturn(Optional.of(session));
        when(sessionRepository.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(roundRepository.findAllBySessionIdOrderByRoundOrderAsc(sessionId)).thenReturn(List.of(round));
        when(paymentClient.consumeInterviewQuota(reservationId, sessionId)).thenReturn(true);
        when(interviewAgent.askNextQuestion(any(), any(), any(), any(), eq(1), eq(3))).thenReturn(
                AgentQuestionResponse.builder().questionText("Q1?").questionCategory("Java").difficulty("MEDIUM").build());
        when(questionRepository.save(any())).thenAnswer(inv -> {
            InterviewQuestion q = inv.getArgument(0);
            if (q.getId() == null) q.setId(UUID.randomUUID());
            return q;
        });

        sessionService.startSession(sessionId, userId);
        assertEquals(InterviewStatus.IN_PROGRESS, session.getStatus());
        assertEquals("CONSUMED", session.getQuotaStatus());
        verify(paymentClient, times(1)).consumeInterviewQuota(reservationId, sessionId);

        // Idempotent duplicate startSession does not consume quota again
        InterviewQuestion q1 = InterviewQuestion.builder()
                .id(UUID.randomUUID()).round(round).questionOrder(1)
                .questionText("Q1?").questionStatus(QuestionStatus.PENDING).isFollowUp(false).build();
        when(questionRepository.findAllByRoundIdOrderByQuestionOrderAsc(round.getId())).thenReturn(List.of(q1));
        sessionService.startSession(sessionId, userId);
        verify(paymentClient, times(1)).consumeInterviewQuota(reservationId, sessionId);

        // Unstarted CREATED session cancellation releases reservation
        UUID unstartedId = UUID.randomUUID();
        UUID unstartedRes = UUID.randomUUID();
        InterviewSession unstarted = InterviewSession.builder()
                .id(unstartedId).userId(userId).status(InterviewStatus.CREATED)
                .quotaReservationId(unstartedRes).quotaStatus("RESERVED").build();
        when(sessionRepository.findByIdForUpdate(unstartedId)).thenReturn(Optional.of(unstarted));
        when(paymentClient.releaseInterviewQuota(eq(unstartedRes), anyString())).thenReturn(true);

        lifecycleService.cancelUnstartedSession(unstartedId, userId);
        assertEquals(InterviewStatus.CANCELLED, unstarted.getStatus());
        assertEquals("RELEASED", unstarted.getQuotaStatus());
        verify(paymentClient, times(1)).releaseInterviewQuota(eq(unstartedRes), anyString());
    }

    @Test
    void expirySchedulerReapsAbandonedCreatedSessionsAndReconcilesPendingQuota() {
        UUID userId = UUID.randomUUID();
        UUID expiredCreatedId = UUID.randomUUID();
        UUID expiredResId = UUID.randomUUID();
        InterviewSession expiredCreated = InterviewSession.builder()
                .id(expiredCreatedId).userId(userId).status(InterviewStatus.CREATED)
                .expiresAt(LocalDateTime.now().minusMinutes(5))
                .quotaReservationId(expiredResId).quotaStatus("RESERVED").build();

        UUID pendingConsumeResId = UUID.randomUUID();
        InterviewSession pendingConsume = InterviewSession.builder()
                .id(UUID.randomUUID()).userId(userId).status(InterviewStatus.IN_PROGRESS)
                .quotaReservationId(pendingConsumeResId).quotaStatus("CONSUME_PENDING").build();

        when(sessionRepository.findAllByStatusIn(anyList())).thenReturn(List.of());
        when(sessionRepository.findAllByStatusAndExpiresAtBefore(eq(InterviewStatus.CREATED), any()))
                .thenReturn(List.of(expiredCreated));
        when(sessionRepository.findByIdForUpdate(expiredCreatedId)).thenReturn(Optional.of(expiredCreated));
        when(paymentClient.releaseInterviewQuota(eq(expiredResId), anyString())).thenReturn(true);
        when(sessionRepository.findByQuotaStatusIn(anyList(), any())).thenReturn(List.of(pendingConsume));
        when(paymentClient.consumeInterviewQuota(pendingConsumeResId, pendingConsume.getId())).thenReturn(true);

        SessionExpiryScheduler scheduler = new SessionExpiryScheduler(sessionRepository, flowCoordinator);
        scheduler.setLifecycleService(lifecycleService);
        scheduler.setEntitlementService(entitlementService);

        scheduler.enforceExpiredSessions();

        assertEquals(InterviewStatus.CANCELLED, expiredCreated.getStatus());
        assertEquals("RELEASED", expiredCreated.getQuotaStatus());
        assertEquals("CONSUMED", pendingConsume.getQuotaStatus());
    }

    @Test
    void paymentClientFailsClosedWhenTokenMissingAndThrowsOnQuotaExceeded() {
        InterviewBillingProperties props = new InterviewBillingProperties();
        props.setRemoteQuotaEnforced(true);
        props.setInternalToken("");
        InterviewPaymentClient strictClient = new InterviewPaymentClient(props);

        assertThrows(QuotaServiceUnavailableException.class,
                () -> strictClient.reserveInterviewQuota(UUID.randomUUID(), "idem-1"));

        // Pro/Pro Plus users are NOT blocked by local interview_usage when remote quota is authoritative
        when(paymentClient.reserveInterviewQuota(any(), any())).thenReturn(UUID.randomUUID());
        assertDoesNotThrow(() -> entitlementService.reserveSessionQuota(UUID.randomUUID()));
        verify(usageRepository, never()).findByUserIdForUpdate(any());

        when(paymentClient.reserveInterviewQuota(any(), any()))
                .thenThrow(new QuotaExceededException("Limit reached"));
        assertThrows(QuotaExceededException.class,
                () -> entitlementService.reserveRemoteQuota(UUID.randomUUID(), "idem-over"));
    }
}
