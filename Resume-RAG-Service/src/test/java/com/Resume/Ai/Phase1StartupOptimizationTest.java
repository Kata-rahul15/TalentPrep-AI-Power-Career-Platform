package com.Resume.Ai;

import com.Resume.Ai.analysis.ResumeAiAnalyzer;
import com.Resume.Ai.billing.AiUsageCaptureAdvisor;
import com.Resume.Ai.billing.AiUsageOutboxService;
import com.Resume.Ai.billing.PaymentBillingClient;
import com.Resume.Ai.billing.ResumeAiUsageOutboxRepository;
import com.Resume.Ai.billing.ResumeBillingProperties;
import com.Resume.Ai.config.AsyncConfig;
import com.Resume.Ai.config.RedisConfig;
import com.Resume.Ai.config.ResumeValidationProperties;
import com.Resume.Ai.config.SpringAiConfig;
import com.Resume.Ai.parser.ResumeParser;
import com.Resume.Ai.validation.ResumeFileValidator;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.repository.support.RedisRepositoryFactoryBean;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Phase1StartupOptimizationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    StubAiAndDataBeans.class,
                    SpringAiConfig.class,
                    ResumeAiAnalyzer.class,
                    ResumeParser.class,
                    ResumeValidationProperties.class,
                    ResumeFileValidator.class,
                    RedisConfig.class,
                    AsyncConfig.class,
                    ResumeBillingProperties.class,
                    AiUsageCaptureAdvisor.class,
                    AiUsageOutboxService.class
            );

    @Test
    void failsFastWhenGroqApiKeyIsMissing() {
        contextRunner
                .withPropertyValues("talentprep.billing.usage-reporting-enabled=false")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(BeanCreationException.class)
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("GROQ_API_KEY is required");
                });
    }

    @Test
    void defersTikaAndSecondOpenAiClientWhileKeepingPrimaryClientAndRedisTemplate() throws Exception {
        contextRunner
                .withConfiguration(AutoConfigurations.of(DataRedisRepositoriesAutoConfiguration.class))
                .withPropertyValues(
                        "GROQ_API_KEY=test-groq-key",
                        "spring.data.redis.repositories.enabled=false",
                        "talentprep.billing.usage-reporting-enabled=false"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    // Primary ChatClient and metered EmbeddingModel are initialized normally.
                    assertThat(context).hasBean("chatClient");
                    assertThat(context.getBean(ChatClient.class)).isSameAs(context.getBean("chatClient"));
                    assertThat(context).hasBean("embeddingModel");
                    assertThat(context.getBean(EmbeddingModel.class))
                            .isInstanceOf(com.Resume.Ai.billing.MeteredEmbeddingModel.class);

                    // Second OpenAiChatModel/ChatClient is NOT eagerly constructed at startup.
                    assertThat(context.getBeanFactory().containsSingleton("resumeAnalysisChatClient"))
                            .isFalse();
                    assertThat(context.getBean(ResumeAiAnalyzer.class)).isNotNull();
                    assertThat(context.getBeanFactory().containsSingleton("resumeAnalysisChatClient"))
                            .isFalse();

                    // Tika AutoDetectParser and Tika detector are NOT instantiated at startup.
                    ResumeParser parser = context.getBean(ResumeParser.class);
                    Field parserField = ResumeParser.class.getDeclaredField("tikaParser");
                    parserField.setAccessible(true);
                    assertThat(parserField.get(parser)).isNull();

                    ResumeFileValidator validator = context.getBean(ResumeFileValidator.class);
                    Field tikaField = ResumeFileValidator.class.getDeclaredField("tika");
                    tikaField.setAccessible(true);
                    assertThat(tikaField.get(validator)).isNull();

                    // Redis repository scanning is disabled while jobRedisTemplate remains intact.
                    assertThat(context).doesNotHaveBean(RedisRepositoryFactoryBean.class);
                    assertThat(context).hasBean("jobRedisTemplate");
                    assertThat(context.getBean("jobRedisTemplate", RedisTemplate.class)).isNotNull();
                });
    }

    @Test
    void outboxStartupRecoveryRunsAsynchronouslyOnUsageCalculationExecutor() throws Exception {
        ResumeAiUsageOutboxRepository outboxRepo = mock(ResumeAiUsageOutboxRepository.class);
        CountDownLatch recoveredOnWorker = new CountDownLatch(1);
        AtomicReference<String> threadName = new AtomicReference<>();

        when(outboxRepo.findPendingCalculation(any())).thenReturn(java.util.List.of());
        when(outboxRepo.findStuckProcessing(any(), any())).thenAnswer(inv -> {
            threadName.set(Thread.currentThread().getName());
            recoveredOnWorker.countDown();
            return java.util.List.of();
        });
        when(outboxRepo.findFailedRecords(any())).thenReturn(java.util.List.of());

        new ApplicationContextRunner()
                .withUserConfiguration(
                        AsyncConfig.class,
                        ResumeBillingProperties.class,
                        com.Resume.Ai.billing.AiPricingProperties.class,
                        com.Resume.Ai.billing.AiCostCalculationService.class,
                        AiUsageOutboxService.class
                )
                .withBean(ResumeAiUsageOutboxRepository.class, () -> outboxRepo)
                .withBean(PaymentBillingClient.class, () -> mock(PaymentBillingClient.class))
                .withPropertyValues("talentprep.billing.usage-reporting-enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    context.publishEvent(mock(ApplicationReadyEvent.class));
                    assertThat(recoveredOnWorker.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(threadName.get()).startsWith("ai-cost-");
                });
    }

    @Configuration
    static class StubAiAndDataBeans {
        @Bean(name = "openAiChatModel")
        ChatModel openAiChatModel() {
            return mock(ChatModel.class);
        }

        @Bean(name = "googleGenAiTextEmbedding")
        EmbeddingModel googleGenAiTextEmbedding() {
            return mock(EmbeddingModel.class);
        }

        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return mock(RedisConnectionFactory.class);
        }

        @Bean
        ResumeAiUsageOutboxRepository resumeAiUsageOutboxRepository() {
            return mock(ResumeAiUsageOutboxRepository.class);
        }

        @Bean
        PaymentBillingClient paymentBillingClient() {
            return mock(PaymentBillingClient.class);
        }
    }
}
