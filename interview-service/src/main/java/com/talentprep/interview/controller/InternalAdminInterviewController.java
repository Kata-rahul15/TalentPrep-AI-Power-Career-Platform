package com.talentprep.interview.controller;

import com.talentprep.interview.entity.InterviewSession;
import com.talentprep.interview.entity.enums.InterviewStatus;
import com.talentprep.interview.repository.InterviewReportRepository;
import com.talentprep.interview.repository.InterviewSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@RestController
@RequestMapping("/internal/admin")
@RequiredArgsConstructor
public class InternalAdminInterviewController {

    private final InterviewSessionRepository sessionRepository;
    private final InterviewReportRepository reportRepository;

    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getPlatformSummary(@RequestParam(defaultValue = "30") int days) {
        int clamped = Math.max(7, Math.min(90, days));
        LocalDate endDay = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDay = endDay.minusDays(clamped - 1L);
        LocalDateTime since = startDay.atStartOfDay();

        Map<LocalDate, Long> dailyBuckets = new LinkedHashMap<>();
        for (LocalDate d = startDay; !d.isAfter(endDay); d = d.plusDays(1)) {
            dailyBuckets.put(d, 0L);
        }
        for (InterviewSession s : sessionRepository.findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(since)) {
            if (s.getCreatedAt() != null) {
                dailyBuckets.computeIfPresent(s.getCreatedAt().toLocalDate(), (k, v) -> v + 1);
            }
        }

        List<Map<String, Object>> trend = dailyBuckets.entrySet().stream()
                .map(e -> {
                    Map<String, Object> pt = new LinkedHashMap<>();
                    pt.put("date", e.getKey().toString());
                    pt.put("count", e.getValue());
                    return pt;
                })
                .toList();

        long completed = sessionRepository.countByStatus(InterviewStatus.COMPLETED)
                + sessionRepository.countByStatus(InterviewStatus.REPORT_GENERATED);
        Double avgScore = reportRepository.findAverageOverallScore();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalSessions", sessionRepository.count());
        body.put("completedSessions", completed);
        body.put("inProgressSessions", sessionRepository.countByStatus(InterviewStatus.IN_PROGRESS));
        body.put("cancelledSessions", sessionRepository.countByStatus(InterviewStatus.CANCELLED));
        body.put("failedSessions", sessionRepository.countByStatus(InterviewStatus.FAILED));
        body.put("totalReports", reportRepository.count());
        body.put("averageOverallScore", avgScore != null ? Math.round(avgScore * 10.0) / 10.0 : null);
        body.put("sessionsInWindow", sessionRepository.countByCreatedAtGreaterThanEqual(since));
        body.put("dailyTrend", trend);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/users/{userId}/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getUserSummary(@PathVariable UUID userId) {
        List<InterviewSession> sessions = sessionRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        long completed = sessionRepository.countByUserIdAndStatus(userId, InterviewStatus.COMPLETED)
                + sessionRepository.countByUserIdAndStatus(userId, InterviewStatus.REPORT_GENERATED);
        Double avgScore = reportRepository.findAverageOverallScoreByUserId(userId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("totalSessions", sessions.size());
        body.put("completedSessions", completed);
        body.put("averageScore", avgScore != null ? Math.round(avgScore * 10.0) / 10.0 : null);
        body.put("lastSessionAt", sessions.isEmpty() ? null : sessions.get(0).getCreatedAt());
        return ResponseEntity.ok(body);
    }
}
