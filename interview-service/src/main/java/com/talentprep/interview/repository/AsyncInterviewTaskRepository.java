package com.talentprep.interview.repository;

import com.talentprep.interview.entity.AsyncInterviewTask;
import com.talentprep.interview.entity.enums.TaskStatus;
import com.talentprep.interview.entity.enums.TaskType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AsyncInterviewTaskRepository extends JpaRepository<AsyncInterviewTask, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM AsyncInterviewTask t WHERE t.id = :id")
    Optional<AsyncInterviewTask> findByIdForUpdate(@Param("id") UUID id);

    Optional<AsyncInterviewTask> findByAnswerIdAndTaskType(UUID answerId, TaskType taskType);

    List<AsyncInterviewTask> findAllBySessionId(UUID sessionId);

    List<AsyncInterviewTask> findAllBySessionIdAndStatus(UUID sessionId, TaskStatus status);

    List<AsyncInterviewTask> findAllBySessionIdAndStatusIn(UUID sessionId, List<TaskStatus> statuses);

    boolean existsBySessionIdAndStatusIn(UUID sessionId, List<TaskStatus> statuses);

    boolean existsBySessionIdAndTaskTypeAndStatusIn(UUID sessionId, TaskType taskType, List<TaskStatus> statuses);

    List<AsyncInterviewTask> findByStatus(TaskStatus status);

    @Query("SELECT t FROM AsyncInterviewTask t WHERE t.status = :status AND t.updatedAt < :threshold")
    List<AsyncInterviewTask> findStaleTasks(
            @Param("status") TaskStatus status,
            @Param("threshold") LocalDateTime threshold
    );

    @Query("SELECT t FROM AsyncInterviewTask t WHERE t.status IN ('PENDING', 'RUNNING') AND t.updatedAt < :threshold AND t.attemptCount < t.maxAttempts")
    List<AsyncInterviewTask> findRecoverableTasks(@Param("threshold") LocalDateTime threshold);
}

