package com.talentprep.payment.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.talentprep.payment.dto.request.AdminUpdatePlanRequest;
import com.talentprep.payment.dto.response.PlanResponse;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.PlanRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class PlanService {

    private final PlanRepository planRepository;
    private final ObjectMapper objectMapper;

    public PlanService(PlanRepository planRepository, ObjectMapper objectMapper) {
        this.planRepository = planRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<PlanResponse> getActivePlans() {
        return planRepository.findAllByActiveTrueOrderByAmountMinorAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PlanResponse> getAllPlans() {
        return planRepository.findAllByOrderByAmountMinorAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Plan requirePlan(PlanCode planCode) {
        return planRepository.findByPlanCode(planCode)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND",
                        "Plan not found: " + planCode));
    }

    @Transactional
    public PlanResponse updatePlan(PlanCode planCode, AdminUpdatePlanRequest request) {
        Plan plan = requirePlan(planCode);
        plan.setName(request.name().trim());
        plan.setDescription(request.description());
        plan.setAmountMinor(request.amountMinor());
        plan.setDurationDays(request.durationDays());
        plan.setActive(request.active());
        try {
            plan.setFeatureLimits(objectMapper.writeValueAsString(request.featureLimits()));
        } catch (Exception ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_FEATURE_LIMITS",
                    "Failed to serialize feature limits.", ex);
        }
        return toResponse(planRepository.save(plan));
    }

    public Map<String, Object> parseFeatureLimits(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    public int extractIntLimit(Map<String, Object> limits, String key, int fallback) {
        Object val = limits.get(key);
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s && !s.isBlank()) {
            try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public PlanResponse toResponse(Plan plan) {
        return new PlanResponse(
                plan.getId(),
                plan.getPlanCode(),
                plan.getName(),
                plan.getDescription(),
                plan.getAmountMinor(),
                plan.getCurrency(),
                plan.getBillingInterval(),
                plan.getDurationDays(),
                parseFeatureLimits(plan.getFeatureLimits()),
                plan.isActive()
        );
    }
}
