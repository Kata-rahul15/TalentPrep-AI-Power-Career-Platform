package com.talentprep.interview.session;

import com.talentprep.interview.entity.AsyncInterviewTask;
import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.entity.enums.TaskStatus;
import com.talentprep.interview.entity.enums.TaskType;
import com.talentprep.interview.repository.AsyncInterviewTaskRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class AsyncTaskRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(AsyncTaskRecoveryService.class);

    private final AsyncInterviewTaskRepository taskRepository;
    private final InterviewSessionRepository sessionRepository;

    public AsyncTaskRecoveryService(AsyncInterviewTaskRepository taskRepository) {
        this(taskRepository, null);
    }

    @Autowired
    public AsyncTaskRecoveryService(
            AsyncInterviewTaskRepository taskRepository,
            InterviewSessionRepository sessionRepository) {
        this.taskRepository = taskRepository;
        this.sessionRepository = sessionRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        log.info("Running startup async interview task recovery sweep...");
        recoverInterruptedTasks();
    }

    @Scheduled(fixedDelay = 30000) // Every 30 seconds
    @Transactional
    public void recoverInterruptedTasks() {
        LocalDateTime staleThreshold = LocalDateTime.now().minusMinutes(2);
        List<AsyncInterviewTask> recoverableTasks = taskRepository.findRecoverableTasks(staleThreshold);

        if (recoverableTasks.isEmpty()) {
            return;
        }

        log.info("Found {} stale/recoverable async interview tasks to process", recoverableTasks.size());
        LocalDateTime now = LocalDateTime.now();

        for (AsyncInterviewTask candidate : recoverableTasks) {
            // Canonical lock order: InterviewSession -> AsyncInterviewTask
            InterviewSession session = sessionRepository != null
                    ? sessionRepository.findByIdForUpdate(candidate.getSessionId()).orElse(null)
                    : null;
            AsyncInterviewTask task = taskRepository.findByIdForUpdate(candidate.getId()).orElse(candidate);

            if (task.getStatus() == TaskStatus.COMPLETED
                    || task.getStatus() == TaskStatus.FAILED
                    || task.getStatus() == TaskStatus.TIMED_OUT) {
                continue;
            }

            boolean sessionTerminal = session != null && (session.getStatus() == InterviewStatus.COMPLETED
                    || session.getStatus() == InterviewStatus.REPORT_GENERATED
                    || session.getStatus() == InterviewStatus.CANCELLED
                    || session.getStatus() == InterviewStatus.FAILED);
            boolean sessionExpired = session != null && session.isTimeExpired(now);

            if ((sessionTerminal || sessionExpired) && task.getTaskType() != TaskType.EVALUATION) {
                task.setStatus(TaskStatus.FAILED);
                task.setCompletedAt(now);
                task.setLastErrorCode(sessionExpired ? "SESSION_EXPIRED" : "SESSION_TERMINATED");
                task.setLastErrorMessage("Stale non-evaluation task closed because session is expired or terminated.");
                taskRepository.save(task);
                continue;
            }

            if (task.getAttemptCount() >= task.getMaxAttempts()) {
                log.warn("Task {} exceeded max attempts ({}); marking as FAILED", task.getId(), task.getMaxAttempts());
                task.setStatus(TaskStatus.FAILED);
                task.setCompletedAt(now);
                task.setLastErrorCode("MAX_ATTEMPTS_EXCEEDED");
                taskRepository.save(task);
            } else {
                log.info("Re-queuing stale async task: id={}, type={}, attempt={}",
                        task.getId(), task.getTaskType(), task.getAttemptCount());
                task.setStatus(TaskStatus.PENDING);
                taskRepository.save(task);
            }
        }
    }
}
