package com.Resume.Ai;

import com.Resume.Ai.Entity.Resume;
import com.Resume.Ai.Repositories.ResumeRepository;
import com.Resume.Ai.agent.tools.ResumeAgentTools;
import com.Resume.Ai.config.JobSearchCacheProperties;
import com.Resume.Ai.config.RagProperties;
import com.Resume.Ai.dto.ResumeChatRequest;
import com.Resume.Ai.dto.ResumeChatResponse;
import com.Resume.Ai.exception.ResumeUnauthorizedAccessException;
import com.Resume.Ai.jobsearch.JobSearchService;
import com.Resume.Ai.jobsearch.provider.JobSearchProvider;
import com.Resume.Ai.profile.ResumeProfile;
import com.Resume.Ai.profile.ResumeProfileService;
import com.Resume.Ai.rag.ResumeKnowledgeService;
import com.Resume.Ai.rag.ResumeRagService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Phase4RegressionTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Test
    @SuppressWarnings("unchecked")
    void jobSearchServiceUsesRedisCacheForMissThenHit() {
        JobSearchProvider provider = mock(JobSearchProvider.class);
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);

        JobSearchCacheProperties cacheProps = new JobSearchCacheProperties();
        cacheProps.setEnabled(true);
        cacheProps.setTtlMinutes(30);

        ObjectNode job = mapper.createObjectNode();
        job.put("job_id", "job-1");
        job.put("title", "Java Backend Developer");
        ArrayNode jobs = mapper.createArrayNode().add(job);
        ObjectNode providerResult = mapper.createObjectNode();
        providerResult.put("provider", "serpapi-google-jobs");
        providerResult.put("count", 1);
        providerResult.set("jobs", jobs);

        when(valueOps.get(anyString())).thenReturn(null).thenReturn(providerResult.toString());
        when(provider.search("Java Backend Developer", "India", 30, 10)).thenReturn(providerResult);

        JobSearchService service = new JobSearchService(provider, redis, cacheProps, mapper);

        JsonNode first = service.search("Java Backend Developer", "India", 30, 10);
        assertThat(first.path("count").asInt()).isEqualTo(1);
        verify(provider, times(1)).search("Java Backend Developer", "India", 30, 10);
        verify(valueOps, times(1)).set(anyString(), eq(providerResult.toString()), eq(Duration.ofMinutes(30)));

        JsonNode second = service.search("Java Backend Developer", "India", 30, 10);
        assertThat(second.path("count").asInt()).isEqualTo(1);
        verify(provider, times(1)).search(any(), any(), any(), any());
    }

    @Test
    void knowledgeServiceEnforcesOwnershipAndQueriesVectorStore() {
        UUID ownerId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        when(resumeRepo.findById(resumeId)).thenReturn(Optional.of(
                Resume.builder().id(resumeId).userId(ownerId).build()));

        VectorStore vectorStore = mock(VectorStore.class);
        Document doc = new Document("Built distributed Spring Boot microservices", Map.of("section", "EXPERIENCE", "chunkIndex", 0));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        RagProperties ragProperties = new RagProperties();
        ResumeKnowledgeService knowledgeService = new ResumeKnowledgeService(resumeRepo, vectorStore, ragProperties);

        assertThatThrownBy(() -> knowledgeService.search(otherUserId, resumeId, "Spring Boot"))
                .isInstanceOf(ResumeUnauthorizedAccessException.class);

        List<Document> results = knowledgeService.search(ownerId, resumeId, "Spring Boot");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getText()).contains("Spring Boot microservices");
    }

    @Test
    void ragServiceReturnsGroundedAnswerAndSources() {
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        when(resumeRepo.findByUserIdAndActiveTrue(userId)).thenReturn(Optional.of(
                Resume.builder().id(resumeId).userId(userId).active(true).build()));

        ResumeKnowledgeService knowledge = mock(ResumeKnowledgeService.class);
        Document chunk = new Document("Java 17, Spring Boot, Redis", Map.of("section", "SKILLS", "chunkIndex", 2, "score", 0.91));
        when(knowledge.search(userId, resumeId, "What skills?")).thenReturn(List.of(chunk));

        ChatClient chatClient = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt(any(Prompt.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn("The candidate has Java 17, Spring Boot, and Redis skills.");

        ResumeRagService ragService = new ResumeRagService(resumeRepo, knowledge, chatClient);
        ResumeChatRequest request = new ResumeChatRequest();
        request.setQuestion("What skills?");

        ResumeChatResponse response = ragService.answerQuestion(userId, request);
        assertThat(response.getAnswer()).contains("Java 17");
        assertThat(response.getSources()).hasSize(1);
        assertThat(response.getSources().get(0).getSection()).isEqualTo("SKILLS");
    }

    @Test
    void agentToolsExposeProfileEvidenceAndJobDiscovery() {
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        ResumeProfileService profiles = mock(ResumeProfileService.class);
        when(profiles.getProfile(resumeId, userId)).thenReturn(ResumeProfile.builder()
                .candidateId(userId)
                .resumeId(resumeId)
                .name("Test Candidate")
                .targetRoles(List.of("Java Backend Developer"))
                .build());

        ResumeKnowledgeService knowledge = mock(ResumeKnowledgeService.class);
        when(knowledge.search(userId, resumeId, "microservices"))
                .thenReturn(List.of(new Document("Implemented REST APIs", Map.of("section", "EXPERIENCE"))));

        JobSearchService jobSearch = mock(JobSearchService.class);
        ObjectNode jobsResp = mapper.createObjectNode().put("count", 1);
        when(jobSearch.searchForTargetRoles(List.of("Java Backend Developer"), "Hyderabad", 30, 10)).thenReturn(jobsResp);
        when(jobSearch.getJob("job-123")).thenReturn(mapper.createObjectNode().put("jobId", "job-123"));

        ResumeAgentTools tools = new ResumeAgentTools(userId, resumeId, profiles, knowledge, mapper, jobSearch);

        assertThat(tools.getResumeProfile()).contains("Test Candidate");
        assertThat(tools.searchResumeEvidence("microservices")).contains("Implemented REST APIs");
        assertThat(tools.searchResumeEvidence("microservices")).contains("already performed");
        assertThat(tools.findJobsForMe("Hyderabad", 30)).contains("\"count\":1");
        assertThat(tools.getJobDetails("job-123")).contains("job-123");
        assertThat(tools.getToolTrace()).hasSize(5);
    }
}
