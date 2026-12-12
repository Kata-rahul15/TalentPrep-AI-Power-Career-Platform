package com.talentprep.payment.config;

import com.talentprep.payment.entity.ModelPricing;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.PlatformSetting;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.repository.ModelPricingRepository;
import com.talentprep.payment.repository.PlanRepository;
import com.talentprep.payment.repository.PlatformSettingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class PaymentSeedInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PaymentSeedInitializer.class);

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
        long startNanos = System.nanoTime();

        int insertedPlans = seedMissingPlans();
        int insertedPricing = seedMissingPricing();
        int insertedSettings = seedMissingSettings();

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        if (insertedPlans > 0 || insertedPricing > 0 || insertedSettings > 0) {
            log.info("[SEED] Seeded plans={}, modelPricing={}, platformSettings={} in {} ms",
                    insertedPlans, insertedPricing, insertedSettings, elapsedMs);
        } else {
            log.debug("[SEED] Verified baseline plans, pricing, and settings in {} ms (no inserts needed)", elapsedMs);
        }
    }

    private int seedMissingPlans() {
        Set<PlanCode> existingCodes = EnumSet.noneOf(PlanCode.class);
        for (Plan p : planRepository.findAll()) {
            if (p.getPlanCode() != null) {
                existingCodes.add(p.getPlanCode());
            }
        }

        List<Plan> toCreate = new ArrayList<>();
        addPlanIfMissing(existingCodes, toCreate,
                UUID.fromString("11111111-1111-1111-1111-111111111101"),
                PlanCode.FREE,
                "Free",
                "Starter access for resume evaluation and mock interviews",
                0L,
                "{\"resumeUploadsPerMonth\":3,\"interviewSessionsPerMonth\":3,\"aiAgentMessagesPerMonth\":30,\"jobMatchesPerMonth\":10,\"premiumResumeFeatures\":false,\"premiumInterviewFeatures\":false,\"aiAllowanceLabel\":\"Standard\"}");
        addPlanIfMissing(existingCodes, toCreate,
                UUID.fromString("11111111-1111-1111-1111-111111111102"),
                PlanCode.PRO,
                "Pro",
                "Expanded resume uploads, AI interviews, and premium career intelligence",
                49900L,
                "{\"resumeUploadsPerMonth\":10,\"interviewSessionsPerMonth\":10,\"aiAgentMessagesPerMonth\":200,\"jobMatchesPerMonth\":50,\"premiumResumeFeatures\":true,\"premiumInterviewFeatures\":true,\"aiAllowanceLabel\":\"Expanded\"}");
        addPlanIfMissing(existingCodes, toCreate,
                UUID.fromString("11111111-1111-1111-1111-111111111103"),
                PlanCode.PRO_PLUS,
                "Pro Plus",
                "High-volume career preparation, priority AI coaching, and maximum interview quota",
                99900L,
                "{\"resumeUploadsPerMonth\":50,\"interviewSessionsPerMonth\":50,\"aiAgentMessagesPerMonth\":1000,\"jobMatchesPerMonth\":200,\"premiumResumeFeatures\":true,\"premiumInterviewFeatures\":true,\"aiAllowanceLabel\":\"Maximum\"}");

        if (!toCreate.isEmpty()) {
            planRepository.saveAll(toCreate);
        }
        return toCreate.size();
    }

    private void addPlanIfMissing(Set<PlanCode> existingCodes, List<Plan> toCreate,
                                  UUID id, PlanCode code, String name, String desc, long amountMinor, String limitsJson) {
        if (existingCodes.contains(code)) {
            return;
        }
        toCreate.add(Plan.builder()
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

    private int seedMissingPricing() {
        Set<String> existingKeys = new HashSet<>();
        for (ModelPricing p : pricingRepository.findAll()) {
            existingKeys.add(p.getProvider() + "|" + p.getModel() + "|" + p.getPricingVersion());
        }

        Instant effectiveFrom = Instant.parse("2026-01-01T00:00:00Z");
        List<ModelPricing> toCreate = new ArrayList<>();
        addPricingIfMissing(existingKeys, toCreate, "GROQ", "qwen/qwen3.8-27b", "v1-2026-12", "0.20000000", "0.60000000", effectiveFrom);
        addPricingIfMissing(existingKeys, toCreate, "GROQ", "openai/gpt-oss-120b", "v1-2026-12", "0.15000000", "0.60000000", effectiveFrom);
        addPricingIfMissing(existingKeys, toCreate, "GOOGLE", "gemini-embedding-001", "v1-2026-12", "0.02500000", "0.00000000", effectiveFrom);

        if (!toCreate.isEmpty()) {
            pricingRepository.saveAll(toCreate);
        }
        return toCreate.size();
    }

    private void addPricingIfMissing(Set<String> existingKeys, List<ModelPricing> toCreate,
                                     String provider, String model, String version, String inputRate, String outputRate, Instant effectiveFrom) {
        if (existingKeys.contains(provider + "|" + model + "|" + version)) {
            return;
        }
        toCreate.add(ModelPricing.builder()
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

    private int seedMissingSettings() {
        Set<String> existingKeys = new HashSet<>();
        for (PlatformSetting s : settingRepository.findAll()) {
            existingKeys.add(s.getSettingKey());
        }

        List<PlatformSetting> toCreate = new ArrayList<>();
        addSettingIfMissing(existingKeys, toCreate, "registrationEnabled", "true", "Allow new public user registrations");
        addSettingIfMissing(existingKeys, toCreate, "maintenanceMode", "false", "Enable read-only maintenance notice across client UI");
        addSettingIfMissing(existingKeys, toCreate, "aiMonthlyCostAlertUsd", "100.00", "Monthly AI provider spend threshold for admin alerts");
        addSettingIfMissing(existingKeys, toCreate, "checkoutEnabled", "true", "Allow paid subscription checkouts");

        if (!toCreate.isEmpty()) {
            settingRepository.saveAll(toCreate);
        }
        return toCreate.size();
    }

    private void addSettingIfMissing(Set<String> existingKeys, List<PlatformSetting> toCreate,
                                     String key, String value, String desc) {
        if (existingKeys.contains(key)) {
            return;
        }
        toCreate.add(PlatformSetting.builder()
                .settingKey(key)
                .settingValue(value)
                .description(desc)
                .build());
    }
}
