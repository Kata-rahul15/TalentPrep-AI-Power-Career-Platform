package com.Resume.Ai.controller;

import com.Resume.Ai.Entity.Resume;
import com.Resume.Ai.Repositories.ResumeEvaluationRepository;
import com.Resume.Ai.Repositories.ResumeJobMatchRepository;
import com.Resume.Ai.Repositories.ResumeRepository;
import com.Resume.Ai.agent.domain.ResumeAgentMessageRepository;
import com.Resume.Ai.enums.ResumeStatus;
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
public class InternalAdminResumeController {

    private final ResumeRepository resumeRepository;
    private final ResumeEvaluationRepository evaluationRepository;
    private final ResumeJobMatchRepository jobMatchRepository;
    private final ResumeAgentMessageRepository agentMessageRepository;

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
        for (Resume r : resumeRepository.findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(since)) {
            if (r.getCreatedAt() != null) {
                dailyBuckets.computeIfPresent(r.getCreatedAt().toLocalDate(), (k, v) -> v + 1);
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

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalResumes", resumeRepository.count());
        body.put("readyResumes", resumeRepository.countByStatus(ResumeStatus.READY));
        body.put("failedResumes", resumeRepository.countByStatus(ResumeStatus.FAILED));
        body.put("totalEvaluations", evaluationRepository.count());
        body.put("totalJobMatches", jobMatchRepository.count());
        body.put("totalAgentMessages", agentMessageRepository.count());
        body.put("resumesInWindow", resumeRepository.countByCreatedAtGreaterThanEqual(since));
        body.put("dailyTrend", trend);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/users/{userId}/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getUserSummary(@PathVariable UUID userId) {
        long resumeCount = resumeRepository.countByUserId(userId);
        Optional<Resume> activeOpt = resumeRepository.findFirstByUserIdAndActiveTrueOrderByCreatedAtDesc(userId);
        Integer latestAtsScore = activeOpt
                .flatMap(r -> evaluationRepository.findByResume_Id(r.getId()))
                .map(ev -> ev.getAtsScore())
                .orElse(null);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("resumeCount", resumeCount);
        body.put("activeResumeStatus", activeOpt.map(r -> r.getStatus() != null ? r.getStatus().name() : null).orElse(null));
        body.put("latestAtsScore", latestAtsScore);
        body.put("jobMatchCount", jobMatchRepository.countByResume_UserId(userId));
        body.put("agentMessageCount", agentMessageRepository.countByUserId(userId));
        return ResponseEntity.ok(body);
    }
}
