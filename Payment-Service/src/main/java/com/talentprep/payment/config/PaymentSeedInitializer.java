package com.talentprep.payment.config;

import com.talentprep.payment.entity.ModelPricing;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.PlatformSetting;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.repository.ModelPricingRepository;
import com.talentprep.payment.repository.PlanRepository;
import com.talentprep.payment.repository.PlatformSettingRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Component
public class PaymentSeedInitializer implements ApplicationRunner {

    private final PlanRepository planRepository;
    private final ModelPricingRepository pricingRepository;
    private final PlatformSettingRepository settingRepository;

    public PaymentSeedInitializer(
            PlanRepository planRepository,
            ModelPricingRepository pricingRepository,
            PlatformSettingRepository settingRepository) {
        this.planRepository = planRepository;
        this.pricingRepository = pricingRepository;
        this.settingRepository = settingRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedPlanIfMissing(
                UUID.fromString("11111111-1111-1111-1111-111111111101"),
                PlanCode.FREE,
                "Free",
                "Starter access for resume evaluation and mock interviews",
                0L,
                "{\"resumeUploadsPerMonth\":3,\"interviewSessionsPerMonth\":3,\"aiAgentMessagesPerMonth\":30,\"jobMatchesPerMonth\":10,\"premiumResumeFeatures\":false,\"premiumInterviewFeatures\":false,\"aiAllowanceLabel\":\"Standard\"}");
        seedPlanIfMissing(
                UUID.fromString("11111111-1111-1111-1111-111111111102"),
                PlanCode.PRO,
                "Pro",
                "Expanded resume uploads, AI interviews, and premium career intelligence",
                49900L,
                "{\"resumeUploadsPerMonth\":10,\"interviewSessionsPerMonth\":10,\"aiAgentMessagesPerMonth\":200,\"jobMatchesPerMonth\":50,\"premiumResumeFeatures\":true,\"premiumInterviewFeatures\":true,\"aiAllowanceLabel\":\"Expanded\"}");
        seedPlanIfMissing(
                UUID.fromString("11111111-1111-1111-1111-111111111103"),
                PlanCode.PRO_PLUS,
                "Pro Plus",
                "High-volume career preparation, priority AI coaching, and maximum interview quota",
                99900L,
                "{\"resumeUploadsPerMonth\":50,\"interviewSessionsPerMonth\":50,\"aiAgentMessagesPerMonth\":1000,\"jobMatchesPerMonth\":200,\"premiumResumeFeatures\":true,\"premiumInterviewFeatures\":true,\"aiAllowanceLabel\":\"Maximum\"}");

        Instant effectiveFrom = Instant.parse("2026-01-01T00:00:00Z");
        seedPricingIfMissing("GROQ", "qwen/qwen3.8-27b", "v1-2026-12", "0.20000000", "0.60000000", effectiveFrom);
        seedPricingIfMissing("GROQ", "openai/gpt-oss-120b", "v1-2026-12", "0.15000000", "0.60000000", effectiveFrom);
        seedPricingIfMissing("GOOGLE", "gemini-embedding-001", "v1-2026-12", "0.02500000", "0.00000000", effectiveFrom);

        seedSettingIfMissing("registrationEnabled", "true", "Allow new public user registrations");
        seedSettingIfMissing("maintenanceMode", "false", "Enable read-only maintenance notice across client UI");
        seedSettingIfMissing("aiMonthlyCostAlertUsd", "100.00", "Monthly AI provider spend threshold for admin alerts");
        seedSettingIfMissing("checkoutEnabled", "true", "Allow paid subscription checkouts");
    }

    private void seedPlanIfMissing(UUID id, PlanCode code, String name, String desc, long amountMinor, String limitsJson) {
        if (planRepository.findByPlanCode(code).isPresent()) return;
        planRepository.save(Plan.builder()
                .id(id)
                .planCode(code)
                .name(name)
                .description(desc)
                .amountMinor(amountMinor)
                .currency("INR")
                .billingInterval("MONTHLY")
                .durationDays(30)
                .featureLimits(limitsJson)
                .active(true)
                .build());
    }

    private void seedPricingIfMissing(String provider, String model, String version, String inputRate, String outputRate, Instant effectiveFrom) {
        boolean exists = pricingRepository.findAllByOrderByProviderAscModelAscEffectiveFromDesc().stream()
                .anyMatch(p -> provider.equals(p.getProvider()) && model.equals(p.getModel()) && version.equals(p.getPricingVersion()));
        if (exists) return;
        pricingRepository.save(ModelPricing.builder()
                .provider(provider)
                .model(model)
                .pricingVersion(version)
                .inputRatePerMillion(new BigDecimal(inputRate))
                .outputRatePerMillion(new BigDecimal(outputRate))
                .cachedInputRatePerMillion(BigDecimal.ZERO)
                .currency("USD")
                .effectiveFrom(effectiveFrom)
                .active(true)
                .build());
    }

    private void seedSettingIfMissing(String key, String value, String desc) {
        if (settingRepository.existsById(key)) return;
        settingRepository.save(PlatformSetting.builder()
                .settingKey(key)
                .settingValue(value)
                .description(desc)
                .build());
    }
}
