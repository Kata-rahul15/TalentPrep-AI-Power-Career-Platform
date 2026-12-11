package com.talentprep.payment.service;

import com.talentprep.payment.config.JobsProperties;
import com.talentprep.payment.entity.ScheduledJobExecution;
import com.talentprep.payment.entity.enums.JobExecutionStatus;
import com.talentprep.payment.repository.ScheduledJobExecutionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.function.IntSupplier;

@Service
public class ScheduledJobService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledJobService.class);

    private final ScheduledJobExecutionRepository jobRepository;
    private final JobsProperties jobsProperties;

    public ScheduledJobService(
            ScheduledJobExecutionRepository jobRepository,
            JobsProperties jobsProperties) {
        this.jobRepository = jobRepository;
        this.jobsProperties = jobsProperties;
    }

    public boolean runWithLease(String jobName, String executionKey, IntSupplier task) {
        Optional<ScheduledJobExecution> claimed = tryClaim(jobName, executionKey);
        if (claimed.isEmpty()) {
            return false;
        }
        ScheduledJobExecution exec = claimed.get();
        try {
            int processed = task.getAsInt();
            markSucceeded(exec.getId(), processed);
            return true;
        } catch (Exception ex) {
            markFailed(exec.getId(), ex.getMessage());
            log.error("[JOB] {} key={} failed: {}", jobName, executionKey, ex.getMessage(), ex);
            return false;
        }
    }

    @Transactional
    public Optional<ScheduledJobExecution> tryClaim(String jobName, String executionKey) {
        Instant now = Instant.now();
        Instant leaseUntil = now.plusSeconds(jobsProperties.getLockLeaseSeconds());
        Optional<ScheduledJobExecution> existingOpt = jobRepository.findByJobNameAndExecutionKey(jobName, executionKey);

        if (existingOpt.isPresent()) {
            ScheduledJobExecution existing = existingOpt.get();
            if (existing.getStatus() == JobExecutionStatus.SUCCEEDED) {
                return Optional.empty();
            }
            if (existing.getStatus() == JobExecutionStatus.RUNNING
                    && existing.getLeaseUntil() != null
                    && existing.getLeaseUntil().isAfter(now)) {
                return Optional.empty();
            }
            existing.setStatus(JobExecutionStatus.RUNNING);
            existing.setLockedBy(jobsProperties.getInstanceId());
            existing.setLeaseUntil(leaseUntil);
            existing.setStartedAt(now);
            existing.setAttempts(existing.getAttempts() + 1);
            existing.setErrorMessage(null);
            return Optional.of(jobRepository.save(existing));
        }

        try {
            ScheduledJobExecution created = ScheduledJobExecution.builder()
                    .jobName(jobName)
                    .executionKey(executionKey)
                    .status(JobExecutionStatus.RUNNING)
                    .lockedBy(jobsProperties.getInstanceId())
                    .leaseUntil(leaseUntil)
                    .startedAt(now)
                    .attempts(1)
                    .processedCount(0)
                    .build();
            return Optional.of(jobRepository.saveAndFlush(created));
        } catch (DataIntegrityViolationException concurrentInsert) {
            return Optional.empty();
        }
    }

    @Transactional
    public void markSucceeded(java.util.UUID executionId, int processedCount) {
        jobRepository.findById(executionId).ifPresent(exec -> {
            exec.setStatus(JobExecutionStatus.SUCCEEDED);
            exec.setProcessedCount(processedCount);
            exec.setCompletedAt(Instant.now());
            exec.setLeaseUntil(null);
            exec.setErrorMessage(null);
            jobRepository.save(exec);
        });
    }

    @Transactional
    public void markFailed(java.util.UUID executionId, String errorMessage) {
        jobRepository.findById(executionId).ifPresent(exec -> {
            exec.setStatus(JobExecutionStatus.FAILED);
            exec.setCompletedAt(Instant.now());
            exec.setLeaseUntil(null);
            exec.setErrorMessage(errorMessage);
            jobRepository.save(exec);
        });
    }
}
