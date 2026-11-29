package com.talentprep.interview.config;

import com.talentprep.interview.entity.enums.RoundType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.*;

/**
 * Authoritative backend policy for interview durations, question limits, and follow-up caps.
 */
@Data
@ConfigurationProperties(prefix = "talentprep.interview")
public class InterviewPolicyProperties {

    private int defaultDurationMinutes = 45;
    private long expiryCheckIntervalMs = 5000L;
    private int maxFollowUpDepth = 1;
    private int maxFollowUpsPerPrimary = 1;
    private long minRemainingSecondsForFollowUp = 180L;
    private long minRemainingSecondsForNextQuestion = 60L;

    private Map<Integer, DurationProfile> conversationalProfiles = new LinkedHashMap<>(Map.of(
            15, new DurationProfile(3, 3, 6),
            30, new DurationProfile(6, 6, 12),
            45, new DurationProfile(9, 8, 17),
            60, new DurationProfile(12, 10, 22)
    ));

    private Map<Integer, Integer> codingProblems = new LinkedHashMap<>(Map.of(
            15, 1,
            30, 2,
            45, 2,
            60, 2,
            90, 3
    ));

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DurationProfile {
        private int primaryQuestions;
        private int maxFollowUps;
        private int maxTotalQuestions;
    }

    /**
     * Validates durationMinutes against the selected round types. Uses defaultDurationMinutes only
     * when requestedDuration is null; rejects unsupported values explicitly.
     */
    public int resolveAndValidateDuration(List<RoundType> rounds, Integer requestedDuration) {
        int resolved = requestedDuration == null ? defaultDurationMinutes : requestedDuration;
        if (resolved <= 0) {
            throw new IllegalArgumentException("Interview duration must be a positive number of minutes.");
        }

        boolean hasCoding = rounds != null && rounds.stream().anyMatch(r -> r == RoundType.CODING);
        boolean hasConversational = rounds != null && rounds.stream().anyMatch(r -> r != RoundType.CODING);

        if (hasConversational && !conversationalProfiles.containsKey(resolved)) {
            throw new IllegalArgumentException(
                    "Unsupported duration for conversational interview: " + resolved
                            + " minutes. Supported durations are: " + sortedKeys(conversationalProfiles.keySet()));
        }

        if (hasCoding && !codingProblems.containsKey(resolved)) {
            throw new IllegalArgumentException(
                    "Unsupported duration for coding interview: " + resolved
                            + " minutes. Supported durations are: " + sortedKeys(codingProblems.keySet()));
        }

        return resolved;
    }

    public DurationProfile getConversationalProfile(int durationMinutes) {
        DurationProfile profile = conversationalProfiles.get(durationMinutes);
        if (profile == null) {
            throw new IllegalArgumentException("No conversational policy configured for duration: " + durationMinutes);
        }
        return profile;
    }

    public int getCodingProblemCount(int durationMinutes) {
        Integer count = codingProblems.get(durationMinutes);
        if (count == null) {
            throw new IllegalArgumentException("No coding problem policy configured for duration: " + durationMinutes);
        }
        return count;
    }

    /**
     * Distributes the session-wide primary-question budget across non-coding rounds while giving
     * coding rounds their configured problem count.
     */
    public List<Integer> distributePrimaryQuestions(List<RoundType> rounds, int durationMinutes) {
        if (rounds == null || rounds.isEmpty()) {
            return List.of();
        }
        List<Integer> conversationalIndices = new ArrayList<>();
        List<Integer> targets = new ArrayList<>(Collections.nCopies(rounds.size(), 0));

        for (int i = 0; i < rounds.size(); i++) {
            RoundType type = rounds.get(i);
            if (type == RoundType.CODING) {
                targets.set(i, getCodingProblemCount(durationMinutes));
            } else {
                conversationalIndices.add(i);
            }
        }

        if (!conversationalIndices.isEmpty()) {
            int totalPrimary = getConversationalProfile(durationMinutes).getPrimaryQuestions();
            int n = conversationalIndices.size();
            int base = totalPrimary / n;
            int remainder = totalPrimary % n;
            for (int k = 0; k < n; k++) {
                int roundTarget = base + (k < remainder ? 1 : 0);
                targets.set(conversationalIndices.get(k), Math.max(1, roundTarget));
            }
        }

        return targets;
    }

    private List<Integer> sortedKeys(Set<Integer> keys) {
        return keys.stream().sorted().toList();
    }
}
