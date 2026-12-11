package com.talentprep.payment.repository;

import com.talentprep.payment.entity.ScheduledJobExecution;
import com.talentprep.payment.entity.enums.JobExecutionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ScheduledJobExecutionRepository extends JpaRepository<ScheduledJobExecution, UUID> {

    Optional<ScheduledJobExecution> findByJobNameAndExecutionKey(String jobName, String executionKey);

    Page<ScheduledJobExecution> findAllByOrderByStartedAtDesc(Pageable pageable);

    long countByStatus(JobExecutionStatus status);
}
