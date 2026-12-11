package com.talentprep.payment.service;

import com.talentprep.payment.dto.internal.FinalizeQuotaRequest;
import com.talentprep.payment.dto.internal.QuotaReservationResponse;
import com.talentprep.payment.dto.internal.ReserveQuotaRequest;
import com.talentprep.payment.dto.internal.UsageSyncOutboxPayload;
import com.talentprep.payment.dto.response.QuotaStatusItem;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.QuotaReservation;
import com.talentprep.payment.entity.QuotaUsage;
import com.talentprep.payment.entity.SubscriptionEntitlement;
import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.QuotaReservationStatus;
import com.talentprep.payment.entity.enums.SubscriptionStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.QuotaReservationRepository;
import com.talentprep.payment.repository.QuotaUsageRepository;
import com.talentprep.payment.repository.SubscriptionEntitlementRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class QuotaService {

    private static final Logger log = LoggerFactory.getLogger(QuotaService.class);
    private static final int DEFAULT_RESERVATION_TTL_MINUTES = 15;
    private static final int MAX_RESERVATION_TTL_MINUTES = 1440;

    private final QuotaUsageRepository quotaUsageRepository;
    private final QuotaReservationRepository reservationRepository;
    private final SubscriptionEntitlementRepository entitlementRepository;
    private final PlanService planService;
    private OutboxService outboxService;
    private TransactionTemplate requiresNewTx;

    public QuotaService(
            QuotaUsageRepository quotaUsageRepository,
            QuotaReservationRepository reservationRepository,
            SubscriptionEntitlementRepository entitlementRepository,
            PlanService planService) {
        this.quotaUsageRepository = quotaUsageRepository;
        this.reservationRepository = reservationRepository;
        this.entitlementRepository = entitlementRepository;
        this.planService = planService;
    }

    @Autowired(required = false)
    public void setOutboxService(OutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTx = template;
        }
    }

    @Transactional
    public QuotaReservationResponse reserveQuota(ReserveQuotaRequest request) {
        Optional<QuotaReservation> existing = reservationRepository.findByUserIdAndFeatureKeyAndIdempotencyKey(
                request.userId(), request.featureKey(), request.idempotencyKey());
        if (existing.isPresent()) {
            QuotaReservation res = existing.get();
            QuotaUsage usage = quotaUsageRepository.findById(res.getQuotaUsageId())
                    .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "QUOTA_USAGE_NOT_FOUND", "Quota usage missing."));
            return toReservationResponse(res, usage);
        }

        Instant now = Instant.now();
        QuotaUsage usage = getOrCreateCurrentPeriodUsageForUpdate(request.userId(), request.featureKey(), now);

        if (usage.totalCommitted() >= usage.getLimitCount()) {
            throw new PaymentException(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED",
                    String.format("Monthly %s quota (%d/%d) exhausted for plan %s.",
                            request.featureKey(), usage.totalCommitted(), usage.getLimitCount(), usage.getPlanCode()));
        }

        usage.setReservedCount(usage.getReservedCount() + 1);
        QuotaUsage savedUsage = quotaUsageRepository.save(usage);

        int ttlMinutes = request.ttlMinutes() != null
                ? Math.max(1, Math.min(MAX_RESERVATION_TTL_MINUTES, request.ttlMinutes()))
                : (request.featureKey() == FeatureKey.INTERVIEW_SESSION ? MAX_RESERVATION_TTL_MINUTES : DEFAULT_RESERVATION_TTL_MINUTES);

        QuotaReservation reservation = QuotaReservation.builder()
                .quotaUsageId(savedUsage.getId())
                .userId(request.userId())
                .featureKey(request.featureKey())
                .idempotencyKey(request.idempotencyKey())
                .resourceReferenceId(request.resourceReferenceId())
                .status(QuotaReservationStatus.RESERVED)
                .expiresAt(now.plus(ttlMinutes, ChronoUnit.MINUTES))
                .build();

        QuotaReservation savedRes = reservationRepository.save(reservation);
        log.info("[QUOTA_RESERVE] reservationId={} userId={} feature={} plan={} limit={} reserved={} consumed={} remaining={}",
                savedRes.getId(), savedRes.getUserId(), savedRes.getFeatureKey(), savedUsage.getPlanCode(),
                savedUsage.getLimitCount(), savedUsage.getReservedCount(), savedUsage.getConsumedCount(), savedUsage.remaining());
        return toReservationResponse(savedRes, savedUsage);
    }

    @Transactional
    public QuotaReservationResponse consumeQuota(FinalizeQuotaRequest request) {
        QuotaReservation reservation = reservationRepository.findByIdForUpdate(request.reservationId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                        "Quota reservation not found."));
        QuotaUsage usage = quotaUsageRepository.findByIdForUpdate(reservation.getQuotaUsageId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "QUOTA_USAGE_NOT_FOUND",
                        "Quota usage record not found."));

        if (reservation.getStatus() == QuotaReservationStatus.CONSUMED) {
            return toReservationResponse(reservation, usage);
        }
        if (reservation.getStatus() != QuotaReservationStatus.RESERVED) {
            throw new PaymentException(HttpStatus.CONFLICT, "INVALID_RESERVATION_STATE",
                    "Cannot consume reservation in state " + reservation.getStatus());
        }

        usage.setReservedCount(Math.max(0, usage.getReservedCount() - 1));
        usage.setConsumedCount(usage.getConsumedCount() + 1);
        QuotaUsage savedUsage = quotaUsageRepository.save(usage);

        reservation.setStatus(QuotaReservationStatus.CONSUMED);
        if (request.resourceReferenceId() != null && !request.resourceReferenceId().isBlank()) {
            reservation.setResourceReferenceId(request.resourceReferenceId());
        }
        QuotaReservation savedRes = reservationRepository.save(reservation);
        log.info("[QUOTA_CONSUME] reservationId={} userId={} feature={} plan={} consumed={} reserved={} remaining={} resourceRef={}",
                savedRes.getId(), savedRes.getUserId(), savedRes.getFeatureKey(), savedUsage.getPlanCode(),
                savedUsage.getConsumedCount(), savedUsage.getReservedCount(), savedUsage.remaining(),
                savedRes.getResourceReferenceId());

        enqueueQuotaAuthSync(savedRes, savedUsage);
        return toReservationResponse(savedRes, savedUsage);
    }

    @Transactional
    public QuotaReservationResponse releaseQuota(FinalizeQuotaRequest request) {
        QuotaReservation reservation = reservationRepository.findByIdForUpdate(request.reservationId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                        "Quota reservation not found."));
        QuotaUsage usage = quotaUsageRepository.findByIdForUpdate(reservation.getQuotaUsageId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "QUOTA_USAGE_NOT_FOUND",
                        "Quota usage record not found."));

        if (reservation.getStatus() == QuotaReservationStatus.RELEASED
                || reservation.getStatus() == QuotaReservationStatus.EXPIRED
                || reservation.getStatus() == QuotaReservationStatus.CONSUMED) {
            return toReservationResponse(reservation, usage);
        }

        usage.setReservedCount(Math.max(0, usage.getReservedCount() - 1));
        QuotaUsage savedUsage = quotaUsageRepository.save(usage);

        reservation.setStatus(QuotaReservationStatus.RELEASED);
        reservation.setFailureReason(request.failureReason());
        QuotaReservation savedRes = reservationRepository.save(reservation);
        log.info("[QUOTA_RELEASE] reservationId={} userId={} feature={} remaining={} reason={}",
                savedRes.getId(), savedRes.getUserId(), savedRes.getFeatureKey(),
                savedUsage.remaining(), request.failureReason());
        return toReservationResponse(savedRes, savedUsage);
    }

    @Transactional
    public int releaseExpiredReservations() {
        Instant now = Instant.now();
        List<QuotaReservation> stale = reservationRepository.findTop100ByStatusAndExpiresAtBefore(
                QuotaReservationStatus.RESERVED, now);
        int count = 0;
        for (QuotaReservation res : stale) {
            QuotaReservation locked = reservationRepository.findByIdForUpdate(res.getId()).orElse(null);
            if (locked == null || locked.getStatus() != QuotaReservationStatus.RESERVED) {
                continue;
            }
            QuotaUsage usage = quotaUsageRepository.findByIdForUpdate(locked.getQuotaUsageId()).orElse(null);
            if (usage != null) {
                usage.setReservedCount(Math.max(0, usage.getReservedCount() - 1));
                quotaUsageRepository.save(usage);
            }
            locked.setStatus(QuotaReservationStatus.EXPIRED);
            locked.setFailureReason("Reservation timed out before completion.");
            reservationRepository.save(locked);
            count++;
        }
        return count;
    }

    @Transactional
    public void syncQuotaLimitsForUser(UUID userId, PlanCode planCode, Map<String, Object> limits) {
        syncQuotaLimitsAndPeriodForUser(userId, planCode, limits, null, null);
    }

    @Transactional
    public void syncQuotaLimitsAndPeriodForUser(
            UUID userId,
            PlanCode planCode,
            Map<String, Object> limits,
            Instant periodStart,
            Instant periodEnd) {
        Instant now = Instant.now();
        for (FeatureKey key : FeatureKey.values()) {
            QuotaUsage usage = getOrCreateCurrentPeriodUsageForUpdate(userId, key, now);
            usage.setPlanCode(planCode);
            usage.setLimitCount(resolveFeatureLimit(key, limits));
            if (periodEnd != null && periodEnd.isAfter(now)) {
                usage.setPeriodEnd(periodEnd);
            }
            quotaUsageRepository.save(usage);
        }
    }

    @Transactional(readOnly = true)
    public List<QuotaStatusItem> getReadOnlyQuotaStatuses(
            UUID userId,
            PlanCode planCode,
            Map<String, Object> limits,
            Instant fallbackPeriodStart,
            Instant fallbackPeriodEnd) {
        Instant now = Instant.now();
        List<QuotaUsage> activeAll = quotaUsageRepository.findAllByUserIdAndPeriodEndAfter(userId, now);
        List<QuotaStatusItem> items = new ArrayList<>();
        for (FeatureKey key : FeatureKey.values()) {
            int limit = resolveFeatureLimit(key, limits);
            Optional<QuotaUsage> match = activeAll.stream()
                    .filter(q -> q.getFeatureKey() == key && !q.getPeriodStart().isAfter(now))
                    .findFirst();
            if (match.isPresent()) {
                QuotaUsage q = match.get();
                int effectiveRemaining = Math.max(0, limit - q.totalCommitted());
                items.add(new QuotaStatusItem(
                        key,
                        limit,
                        q.getReservedCount(),
                        q.getConsumedCount(),
                        effectiveRemaining,
                        q.getPeriodStart(),
                        q.getPeriodEnd()
                ));
            } else {
                items.add(new QuotaStatusItem(
                        key,
                        limit,
                        0,
                        0,
                        limit,
                        fallbackPeriodStart,
                        fallbackPeriodEnd
                ));
            }
        }
        return items;
    }

    @Transactional
    public List<QuotaStatusItem> getUserQuotaStatuses(UUID userId) {
        Instant now = Instant.now();
        List<QuotaStatusItem> items = new ArrayList<>();
        for (FeatureKey key : FeatureKey.values()) {
            QuotaUsage usage = getOrCreateCurrentPeriodUsageForUpdate(userId, key, now);
            items.add(new QuotaStatusItem(
                    key,
                    usage.getLimitCount(),
                    usage.getReservedCount(),
                    usage.getConsumedCount(),
                    usage.remaining(),
                    usage.getPeriodStart(),
                    usage.getPeriodEnd()
            ));
        }
        return items;
    }

    private QuotaUsage getOrCreateCurrentPeriodUsageForUpdate(UUID userId, FeatureKey featureKey, Instant now) {
        List<QuotaUsage> active = quotaUsageRepository.findActiveForUpdate(userId, featureKey, now);
        EffectiveEntitlement effective = resolveEffectiveEntitlement(userId, now);
        int limit = resolveFeatureLimit(featureKey, effective.limits());

        if (!active.isEmpty()) {
            QuotaUsage current = active.get(0);
            boolean changed = false;
            if (current.getPlanCode() != effective.planCode()) {
                current.setPlanCode(effective.planCode());
                changed = true;
            }
            if (current.getLimitCount() != limit) {
                current.setLimitCount(limit);
                changed = true;
            }
            if (changed) {
                return quotaUsageRepository.save(current);
            }
            return current;
        }

        Instant periodStart = effective.periodStart().truncatedTo(ChronoUnit.MILLIS);
        Instant periodEnd = effective.periodEnd();
        ensureQuotaUsageRowExists(userId, featureKey, effective.planCode(), periodStart, periodEnd, limit);

        List<QuotaUsage> lockedAfterCreate = quotaUsageRepository.findActiveForUpdate(userId, featureKey, Instant.now().plusMillis(10));
        if (!lockedAfterCreate.isEmpty()) {
            QuotaUsage current = lockedAfterCreate.get(0);
            if (current.getPlanCode() != effective.planCode() || current.getLimitCount() != limit) {
                current.setPlanCode(effective.planCode());
                current.setLimitCount(limit);
                return quotaUsageRepository.save(current);
            }
            return current;
        }

        QuotaUsage fallback = QuotaUsage.builder()
                .userId(userId)
                .featureKey(featureKey)
                .planCode(effective.planCode())
                .periodStart(periodStart)
                .periodEnd(periodEnd)
                .limitCount(limit)
                .reservedCount(0)
                .consumedCount(0)
                .build();
        return quotaUsageRepository.save(fallback);
    }

    private void ensureQuotaUsageRowExists(
            UUID userId,
            FeatureKey featureKey,
            PlanCode planCode,
            Instant periodStart,
            Instant periodEnd,
            int limit) {
        if (requiresNewTx != null) {
            try {
                requiresNewTx.executeWithoutResult(status -> {
                    List<QuotaUsage> existing = quotaUsageRepository.findActiveForUpdate(userId, featureKey, Instant.now().plusMillis(10));
                    if (existing.isEmpty()) {
                        quotaUsageRepository.saveAndFlush(QuotaUsage.builder()
                                .userId(userId)
                                .featureKey(featureKey)
                                .planCode(planCode)
                                .periodStart(periodStart)
                                .periodEnd(periodEnd)
                                .limitCount(limit)
                                .reservedCount(0)
                                .consumedCount(0)
                                .build());
                    }
                });
            } catch (DataIntegrityViolationException duplicate) {
                log.debug("[QUOTA_USAGE] Concurrent period initialization handled for user={} feature={}", userId, featureKey);
            }
        }
    }

    private void enqueueQuotaAuthSync(QuotaReservation reservation, QuotaUsage savedUsage) {
        if (outboxService == null) {
            return;
        }
        Instant now = Instant.now();
        List<QuotaUsage> active = quotaUsageRepository.findAllByUserIdAndPeriodEndAfter(reservation.getUserId(), now);
        Integer resumeUsed = savedUsage.getFeatureKey() == FeatureKey.RESUME_UPLOAD ? savedUsage.getConsumedCount() : null;
        Integer resumeLimit = savedUsage.getFeatureKey() == FeatureKey.RESUME_UPLOAD ? savedUsage.getLimitCount() : null;
        Integer interviewUsed = savedUsage.getFeatureKey() == FeatureKey.INTERVIEW_SESSION ? savedUsage.getConsumedCount() : null;
        Integer interviewLimit = savedUsage.getFeatureKey() == FeatureKey.INTERVIEW_SESSION ? savedUsage.getLimitCount() : null;

        for (QuotaUsage q : active) {
            if (q.getFeatureKey() == FeatureKey.RESUME_UPLOAD && resumeUsed == null) {
                resumeUsed = q.getConsumedCount();
                resumeLimit = q.getLimitCount();
            } else if (q.getFeatureKey() == FeatureKey.INTERVIEW_SESSION && interviewUsed == null) {
                interviewUsed = q.getConsumedCount();
                interviewLimit = q.getLimitCount();
            }
        }

        String eventId = "quota-consume-" + reservation.getId();
        outboxService.enqueueUsageSyncEvent(new UsageSyncOutboxPayload(
                eventId,
                "quota-" + reservation.getFeatureKey().name(),
                reservation.getUserId(),
                savedUsage.getPlanCode().name(),
                0L,
                0L,
                0L,
                0L,
                BigDecimal.ZERO,
                "USD",
                savedUsage.getPeriodStart(),
                savedUsage.getPeriodEnd(),
                System.currentTimeMillis(),
                resumeUsed,
                interviewUsed,
                resumeLimit,
                interviewLimit
        ));
    }

    private EffectiveEntitlement resolveEffectiveEntitlement(UUID userId, Instant now) {
        Optional<SubscriptionEntitlement> opt = entitlementRepository.findByUserId(userId);
        if (opt.isPresent()) {
            SubscriptionEntitlement ent = opt.get();
            boolean active = ent.getStatus() == SubscriptionStatus.ACTIVE
                    && (ent.getExpiresAt() == null || ent.getExpiresAt().isAfter(now));
            if (active) {
                Instant start = ent.getEffectiveAt() != null ? ent.getEffectiveAt() : now;
                Instant end = ent.getExpiresAt() != null ? ent.getExpiresAt() : start.plus(30, ChronoUnit.DAYS);
                return new EffectiveEntitlement(
                        ent.getPlanCode(),
                        planService.parseFeatureLimits(ent.getFeatureLimits()),
                        start,
                        end);
            }
        }
        Plan freePlan = planService.requirePlan(PlanCode.FREE);
        LocalDate utcToday = LocalDate.now(ZoneOffset.UTC);
        Instant monthStart = utcToday.withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant monthEnd = utcToday.withDayOfMonth(1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return new EffectiveEntitlement(
                PlanCode.FREE,
                planService.parseFeatureLimits(freePlan.getFeatureLimits()),
                monthStart,
                monthEnd);
    }

    private int resolveFeatureLimit(FeatureKey key, Map<String, Object> limits) {
        return switch (key) {
            case RESUME_UPLOAD -> planService.extractIntLimit(limits, "resumeUploadsPerMonth", 3);
            case INTERVIEW_SESSION -> planService.extractIntLimit(limits, "interviewSessionsPerMonth", 3);
        };
    }

    private QuotaReservationResponse toReservationResponse(QuotaReservation res, QuotaUsage usage) {
        return new QuotaReservationResponse(
                res.getId(),
                res.getUserId(),
                res.getFeatureKey(),
                usage.getPlanCode(),
                res.getStatus(),
                usage.getLimitCount(),
                usage.getReservedCount(),
                usage.getConsumedCount(),
                usage.remaining(),
                usage.getPeriodEnd()
        );
    }

    private record EffectiveEntitlement(
            PlanCode planCode,
            Map<String, Object> limits,
            Instant periodStart,
            Instant periodEnd
    ) {}
}
