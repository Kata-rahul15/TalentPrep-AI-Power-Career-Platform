package com.Resume.Ai.config;

import com.Resume.Ai.billing.AiUsageCaptureAdvisor;
import com.Resume.Ai.billing.AiUsageOutboxService;
import com.Resume.Ai.billing.MeteredEmbeddingModel;
import jakarta.annotation.PostConstruct;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;

/**
 * AI model wiring for TalentPrep.
 * Qwen/Groq remains the application's primary chat model
 * Gpt Model is used for resume parsing
 * Gemini remains the embedding provider
 */
@Configuration
public class SpringAiConfig {

    @Value("${talentprep.ai.resume.api-key:${GROQ_API_KEY:}}")
    private String resumeAnalysisApiKey;

    @PostConstruct
    void validateResumeAnalysisApiKey() {
        if (resumeAnalysisApiKey == null || resumeAnalysisApiKey.isBlank()) {
            throw new IllegalStateException(
                    "GROQ_API_KEY is required for resume analysis. " +
                    "Set GROQ_API_KEY or talentprep.ai.resume.api-key."
            );
        }
    }

    @Bean
    @Primary
    public ChatClient chatClient(
            @Qualifier("openAiChatModel") ChatModel chatModel,
            AiUsageCaptureAdvisor usageAdvisor) {
        return ChatClient.builder(chatModel).defaultAdvisors(usageAdvisor).build();
    }

    @Bean(name = "resumeAnalysisChatClient")
    @Lazy
    public ChatClient resumeAnalysisChatClient(
            @Value("${talentprep.ai.resume.base-url:https://api.groq.com/openai/v1}") String baseUrl,
            @Value("${talentprep.ai.resume.api-key:${GROQ_API_KEY:}}") String apiKey,
            @Value("${talentprep.ai.resume.model:openai/gpt-oss-120b}") String model,
            @Value("${talentprep.ai.resume.temperature:0.1}") Double temperature,
            @Value("${talentprep.ai.resume.max-tokens:4096}") Integer maxTokens,
            AiUsageCaptureAdvisor usageAdvisor) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "GROQ_API_KEY is required for resume analysis. " +
                    "Set GROQ_API_KEY or talentprep.ai.resume.api-key."
            );
        }

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .model(model)
                .temperature(temperature)
                .maxTokens(maxTokens)
                .build();

        OpenAiChatModel resumeModel = OpenAiChatModel.builder()
                .options(options)
                .build();

        return ChatClient.builder(resumeModel).defaultAdvisors(usageAdvisor).build();
    }

    /** Gemini embedding model remains the single vector/embedding provider, wrapped with usage capture. */
    @Bean
    @Primary
    public EmbeddingModel embeddingModel(
            @Qualifier("googleGenAiTextEmbedding") EmbeddingModel embeddingModel,
            AiUsageOutboxService outboxService,
            @Value("${spring.ai.google.genai.embedding.text.options.model:gemini-embedding-001}") String embeddingModelName) {
        return new MeteredEmbeddingModel(embeddingModel, outboxService, "GOOGLE", embeddingModelName);
    }
}
