package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.JobExecutionStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "scheduled_job_executions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_job_name_execution_key", columnNames = {"job_name", "execution_key"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScheduledJobExecution {

    @Id
    private UUID id;

    @Column(name = "job_name", nullable = false, length = 80)
    private String jobName;

    @Column(name = "execution_key", nullable = false, length = 150)
    private String executionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private JobExecutionStatus status;

    @Column(name = "locked_by", length = 120)
    private String lockedBy;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(nullable = false)
    @Builder.Default
    private Integer attempts = 1;

    @Column(name = "processed_count", nullable = false)
    @Builder.Default
    private Integer processedCount = 0;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (startedAt == null) startedAt = Instant.now();
    }
}
