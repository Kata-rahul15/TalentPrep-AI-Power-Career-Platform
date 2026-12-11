package com.Resume.Ai.services;

import com.Resume.Ai.Entity.Resume;
import com.Resume.Ai.Repositories.ResumeChunkRepository;
import com.Resume.Ai.Repositories.ResumeEvaluationRepository;
import com.Resume.Ai.Repositories.ResumeRepository;
import com.Resume.Ai.Repositories.ResumeSectionRepository;
import com.Resume.Ai.analysis.ResumeAiAnalyzer;
import com.Resume.Ai.billing.PaymentBillingClient;
import com.Resume.Ai.billing.ResumeBillingProperties;
import com.Resume.Ai.chunking.Chunk;
import com.Resume.Ai.chunking.ResumeChunker;
import com.Resume.Ai.dto.*;
import com.Resume.Ai.enums.ResumeStatus;
import com.Resume.Ai.exception.QuotaExceededException;
import com.Resume.Ai.exception.QuotaServiceUnavailableException;
import com.Resume.Ai.exception.ResumeStorageException;
import com.Resume.Ai.parser.ParsedResumeText;
import com.Resume.Ai.parser.ResumeParser;
import com.Resume.Ai.storage.FileStorageService;
import com.Resume.Ai.storage.StoredFile;
import com.Resume.Ai.validation.ResumeFileValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResumeQuotaLifecycleTest {

    private ResumeRepository resumeRepository;
    private ResumeSectionRepository sectionRepository;
    private ResumeEvaluationRepository evaluationRepository;
    private ResumeChunkRepository chunkRepository;
    private FileStorageService fileStorageService;
    private ResumeFileValidator fileValidator;
    private ResumeParser resumeParser;
    private ResumeAiAnalyzer resumeAiAnalyzer;
    private ResumeChunker resumeChunker;
    private VectorStore vectorStore;
    private PaymentBillingClient billingClient;
    private TransactionTemplate txTemplate;
    private ResumeProcessingService processingService;
    private ResumeService resumeService;

    private Map<UUID, Resume> resumeStore;

    @BeforeEach
    void setUp() {
        resumeStore = new ConcurrentHashMap<>();
        resumeRepository = mock(ResumeRepository.class);
        when(resumeRepository.save(any(Resume.class))).thenAnswer(inv -> {
            Resume r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            resumeStore.put(r.getId(), r);
            return r;
        });
        when(resumeRepository.findById(any(UUID.class))).thenAnswer(inv ->
                Optional.ofNullable(resumeStore.get(inv.getArgument(0))));

        sectionRepository = mock(ResumeSectionRepository.class);
        evaluationRepository = mock(ResumeEvaluationRepository.class);
        chunkRepository = mock(ResumeChunkRepository.class);
        fileStorageService = mock(FileStorageService.class);
        fileValidator = mock(ResumeFileValidator.class);
        resumeParser = mock(ResumeParser.class);
        resumeAiAnalyzer = mock(ResumeAiAnalyzer.class);
        resumeChunker = mock(ResumeChunker.class);
        vectorStore = mock(VectorStore.class);
        billingClient = mock(PaymentBillingClient.class);

        txTemplate = mock(TransactionTemplate.class);
        when(txTemplate.execute(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            TransactionCallback<Object> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<TransactionStatus> cb = inv.getArgument(0);
            cb.accept(mock(TransactionStatus.class));
            return null;
        }).when(txTemplate).executeWithoutResult(any());

        processingService = spy(new ResumeProcessingService(
                resumeRepository, sectionRepository, evaluationRepository, chunkRepository,
                fileStorageService, resumeParser, resumeAiAnalyzer, resumeChunker, vectorStore, txTemplate));
        processingService.setPaymentBillingClient(billingClient);

        resumeService = new ResumeService(
                resumeRepository, sectionRepository, evaluationRepository, chunkRepository,
                fileStorageService, fileValidator, vectorStore, processingService, txTemplate);
        resumeService.setPaymentBillingClient(billingClient);
    }

    @Test
    void freeUserAllowedThreeAnalysesFourthRejectedImmediatelyBeforeAiExecution() {
        UUID userId = UUID.randomUUID();
        AtomicInteger remaining = new AtomicInteger(3);

        when(billingClient.reserveResumeQuota(eq(userId), anyString())).thenAnswer(inv -> {
            if (remaining.get() <= 0) {
                throw new QuotaExceededException("Monthly resume upload quota exceeded.");
            }
            remaining.decrementAndGet();
            return UUID.randomUUID();
        });
        when(billingClient.consumeResumeQuota(any(), any())).thenReturn(true);
        when(fileStorageService.store(any(), any())).thenAnswer(inv ->
                new StoredFile("stored.pdf", "resumes/stored.pdf", "application/pdf", 100L));

        doNothing().when(processingService).processAsync(any());
        for (int i = 1; i <= 3; i++) {
            MockMultipartFile file = new MockMultipartFile("file", "cv" + i + ".pdf", "application/pdf", "pdf".getBytes());
            ResumeResponse resp = resumeService.uploadResume(ResumeRequest.builder()
                    .userId(userId).resumeName("CV " + i).file(file).build());
            assertEquals(ResumeStatus.PROCESSING, resp.getStatus());
        }

        MockMultipartFile fourth = new MockMultipartFile("file", "cv4.pdf", "application/pdf", "pdf".getBytes());
        assertThrows(QuotaExceededException.class, () -> resumeService.uploadResume(ResumeRequest.builder()
                .userId(userId).resumeName("CV 4").file(fourth).build()));

        // Fourth upload rejected before storage or AI processing
        verify(fileStorageService, times(3)).store(any(), any());
    }

    @Test
    void completionConsumesQuotaImmediatelyAndFailureReleasesReservation() {
        UUID userId = UUID.randomUUID();
        UUID resIdOk = UUID.randomUUID();
        Resume readyCandidate = Resume.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .resumeName("Success CV")
                .originalFilename("cv.pdf")
                .storedFilename("cv.pdf")
                .storagePath("path/cv.pdf")
                .status(ResumeStatus.PROCESSING)
                .quotaReservationId(resIdOk)
                .quotaStatus("RESERVED")
                .build();
        resumeStore.put(readyCandidate.getId(), readyCandidate);

        when(fileStorageService.download("path/cv.pdf")).thenReturn(new ByteArrayResource("hello".getBytes()));
        ParsedResumeText parsed = new ParsedResumeText("Experience in Java and Spring Boot", "Experience in Java and Spring Boot", Map.of());
        when(resumeParser.parse(any(), any())).thenReturn(parsed);

        ResumeAnalysisResponse analysis = new ResumeAnalysisResponse();
        AtsEvaluation ats = new AtsEvaluation();
        AtsScores scores = AtsScores.builder()
                .atsScore(85).keywordMatch(80).formattingScore(85)
                .technicalSkillsScore(90).experienceScore(85).educationScore(80).overallScore(85)
                .build();
        ats.setScores(scores);
        analysis.setAtsEvaluation(ats);
        when(resumeAiAnalyzer.analyze(anyString())).thenReturn(analysis);
        when(resumeChunker.chunk(any(ParsedResumeText.class))).thenReturn(List.of(new Chunk("SUMMARY", 0, "Java Spring")));
        when(billingClient.consumeResumeQuota(resIdOk, readyCandidate.getId())).thenReturn(true);

        processingService.processAsync(readyCandidate.getId());

        assertEquals(ResumeStatus.READY, readyCandidate.getStatus());
        assertEquals("CONSUMED", readyCandidate.getQuotaStatus());
        verify(billingClient, times(1)).consumeResumeQuota(resIdOk, readyCandidate.getId());

        // Failure case releases reservation instead of consuming
        UUID resIdFail = UUID.randomUUID();
        Resume failCandidate = Resume.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .resumeName("Fail CV")
                .originalFilename("bad.pdf")
                .storedFilename("bad.pdf")
                .storagePath("path/bad.pdf")
                .status(ResumeStatus.PROCESSING)
                .quotaReservationId(resIdFail)
                .quotaStatus("RESERVED")
                .build();
        resumeStore.put(failCandidate.getId(), failCandidate);

        when(fileStorageService.download("path/bad.pdf")).thenThrow(new ResumeStorageException("Corrupt file"));
        when(billingClient.releaseResumeQuota(eq(resIdFail), anyString())).thenReturn(true);

        processingService.processAsync(failCandidate.getId());
        assertEquals(ResumeStatus.FAILED, failCandidate.getStatus());
        assertEquals("RELEASED", failCandidate.getQuotaStatus());
        verify(billingClient, times(1)).releaseResumeQuota(eq(resIdFail), anyString());
        verify(billingClient, never()).consumeResumeQuota(eq(resIdFail), any());
    }

    @Test
    void duplicateUploadIdempotencyKeyDoesNotReserveTwice() {
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        Resume existing = Resume.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .resumeName("CV")
                .originalFilename("cv.pdf")
                .storedFilename("cv.pdf")
                .storagePath("p")
                .status(ResumeStatus.PROCESSING)
                .quotaReservationId(reservationId)
                .idempotencyKey("upload-idem-1")
                .build();
        when(resumeRepository.findFirstByUserIdAndIdempotencyKeyOrderByCreatedAtDesc(userId, "upload-idem-1"))
                .thenReturn(Optional.of(existing));

        MockMultipartFile file = new MockMultipartFile("file", "cv.pdf", "application/pdf", "pdf".getBytes());
        ResumeResponse resp = resumeService.uploadResume(ResumeRequest.builder()
                .userId(userId).resumeName("CV").file(file).idempotencyKey("upload-idem-1").build());

        assertEquals(existing.getId(), resp.getId());
        verify(billingClient, never()).reserveResumeQuota(any(), any());
    }

    @Test
    void paymentClientFailsClosedWhenTokenMissing() {
        ResumeBillingProperties props = new ResumeBillingProperties();
        props.setQuotaEnforced(true);
        props.setInternalToken("");
        PaymentBillingClient strictClient = new PaymentBillingClient(props);

        assertThrows(QuotaServiceUnavailableException.class,
                () -> strictClient.reserveResumeQuota(UUID.randomUUID(), "idem-1"));
    }

    @Test
    void pendingQuotaFinalizationsReconcileAfterOutage() {
        UUID resId = UUID.randomUUID();
        Resume pendingConsume = Resume.builder()
                .id(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .quotaReservationId(resId)
                .quotaStatus("CONSUME_PENDING")
                .build();
        resumeStore.put(pendingConsume.getId(), pendingConsume);

        when(resumeRepository.findByQuotaStatusIn(anyList(), any())).thenReturn(List.of(pendingConsume));
        when(billingClient.consumeResumeQuota(resId, pendingConsume.getId())).thenReturn(true);

        processingService.reconcilePendingQuotaFinalizations();
        assertEquals("CONSUMED", pendingConsume.getQuotaStatus());
    }
}
