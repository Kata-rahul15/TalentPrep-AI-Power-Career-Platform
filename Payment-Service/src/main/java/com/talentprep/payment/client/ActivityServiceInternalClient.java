package com.talentprep.payment.client;

import com.talentprep.payment.config.InternalAuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class ActivityServiceInternalClient {

    private static final Logger log = LoggerFactory.getLogger(ActivityServiceInternalClient.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient resumeRestClient;
    private final RestClient interviewRestClient;
    private final InternalAuthProperties internalAuthProperties;

    public ActivityServiceInternalClient(
            @Qualifier("resumeServiceRestClient") RestClient resumeRestClient,
            @Qualifier("interviewServiceRestClient") RestClient interviewRestClient,
            InternalAuthProperties internalAuthProperties) {
        this.resumeRestClient = resumeRestClient;
        this.interviewRestClient = interviewRestClient;
        this.internalAuthProperties = internalAuthProperties;
    }

    public Map<String, Object> getResumePlatformSummary(int days) {
        return fetchSummary(resumeRestClient, "resume-rag-service", "/internal/admin/summary?days=" + days);
    }

    public Map<String, Object> getInterviewPlatformSummary(int days) {
        return fetchSummary(interviewRestClient, "interview-service", "/internal/admin/summary?days=" + days);
    }

    public Map<String, Object> getUserResumeSummary(UUID userId) {
        return fetchSummary(resumeRestClient, "resume-rag-service", "/internal/admin/users/" + userId + "/summary");
    }

    public Map<String, Object> getUserInterviewSummary(UUID userId) {
        return fetchSummary(interviewRestClient, "interview-service", "/internal/admin/users/" + userId + "/summary");
    }

    private Map<String, Object> fetchSummary(RestClient client, String targetName, String uri) {
        String token = internalAuthProperties.getSharedToken() == null ? "" : internalAuthProperties.getSharedToken().trim();
        if (token.isBlank()) {
            return unavailableMap(targetName, "Internal service token not configured");
        }
        try {
            Map<String, Object> result = client.get()
                    .uri(uri)
                    .header("X-Internal-Service-Name", "payment-service")
                    .header("X-Internal-Service-Token", token)
                    .retrieve()
                    .body(MAP_TYPE);
            if (result != null) {
                Map<String, Object> enriched = new LinkedHashMap<>(result);
                enriched.put("available", true);
                return enriched;
            }
            return unavailableMap(targetName, "Empty response");
        } catch (Exception ex) {
            log.debug("[ACTIVITY_CLIENT] Unable to reach {} at {}: {}", targetName, uri, ex.getMessage());
            return unavailableMap(targetName, "Service unreachable");
        }
    }

    private Map<String, Object> unavailableMap(String service, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("available", false);
        m.put("service", service);
        m.put("reason", reason);
        return m;
    }
}
