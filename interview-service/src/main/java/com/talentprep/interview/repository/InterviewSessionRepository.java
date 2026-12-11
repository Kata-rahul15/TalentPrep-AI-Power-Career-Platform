package com.talentprep.interview.repository;

import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface InterviewSessionRepository extends JpaRepository<InterviewSession, UUID> {

    List<InterviewSession> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM InterviewSession s WHERE s.id = :id")
    Optional<InterviewSession> findByIdForUpdate(@Param("id") UUID id);

    List<InterviewSession> findAllByStatusIn(List<InterviewStatus> statuses);

    List<InterviewSession> findAllByStatusAndExpiresAtBefore(InterviewStatus status, java.time.LocalDateTime cutoff);

    List<InterviewSession> findByQuotaStatusIn(List<String> statuses, Pageable pageable);

    @Query("SELECT s FROM InterviewSession s LEFT JOIN FETCH s.rounds WHERE s.id = :id")
    Optional<InterviewSession> findByIdWithRounds(@Param("id") UUID id);

    @Query("SELECT s FROM InterviewSession s LEFT JOIN FETCH s.snapshot WHERE s.id = :id")
    Optional<InterviewSession> findByIdWithSnapshot(@Param("id") UUID id);

    Optional<InterviewSession> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    long countByUserIdAndStatus(UUID userId, InterviewStatus status);

    long countByUserId(UUID userId);

    long countByStatus(InterviewStatus status);

    long countByCreatedAtGreaterThanEqual(java.time.LocalDateTime since);

    List<InterviewSession> findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(java.time.LocalDateTime since);
}

