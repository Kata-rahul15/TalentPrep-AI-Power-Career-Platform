package com.talentprep.interview.repository;

import com.talentprep.interview.entity.InterviewReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface InterviewReportRepository extends JpaRepository<InterviewReport, UUID> {

    Optional<InterviewReport> findBySessionId(UUID sessionId);

    @org.springframework.data.jpa.repository.Query("SELECT AVG(r.overallScore) FROM InterviewReport r")
    Double findAverageOverallScore();

    @org.springframework.data.jpa.repository.Query("SELECT AVG(r.overallScore) FROM InterviewReport r WHERE r.session.userId = :userId")
    Double findAverageOverallScoreByUserId(@org.springframework.data.repository.query.Param("userId") UUID userId);
}

