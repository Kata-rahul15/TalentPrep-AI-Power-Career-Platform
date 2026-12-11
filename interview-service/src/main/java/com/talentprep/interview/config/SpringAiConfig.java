package com.talentprep.interview.config;

import com.talentprep.interview.billing.InterviewAiUsageCaptureAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class SpringAiConfig {

    @Bean
    @Primary
    public ChatClient chatClient(ChatModel chatModel, InterviewAiUsageCaptureAdvisor usageAdvisor) {
        return ChatClient.builder(chatModel).defaultAdvisors(usageAdvisor).build();
    }
}
