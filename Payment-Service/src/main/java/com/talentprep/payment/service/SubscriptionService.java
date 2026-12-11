package com.talentprep.payment.service;

import com.talentprep.payment.config.RazorpayProperties;
import com.talentprep.payment.dto.internal.EntitlementOutboxPayload;
import com.talentprep.payment.dto.internal.EntitlementSnapshotResponse;
import com.talentprep.payment.dto.request.AdminSubscriptionActionRequest;
import com.talentprep.payment.dto.request.AdminSubscriptionGrantRequest;
import com.talentprep.payment.dto.response.BillingOverviewResponse;
import com.talentprep.payment.dto.response.QuotaStatusItem;
import com.talentprep.payment.entity.AdminAuditLog;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.PaymentOrder;
import com.talentprep.payment.entity.Subscription;
import com.talentprep.payment.entity.SubscriptionEntitlement;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import com.talentprep.payment.entity.enums.SubscriptionStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.AdminAuditLogRepository;
import com.talentprep.payment.repository.PaymentOrderRepository;
import com.talentprep.payment.repository.SubscriptionEntitlementRepository;
import com.talentprep.payment.repository.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionEntitlementRepository entitlementRepository;
    private final PaymentOrderRepository orderRepository;
    private final PlanService planService;
    private final QuotaService quotaService;
    private final OutboxService outboxService;
    private final AdminAuditLogRepository auditLogRepository;
    private final RazorpayProperties razorpayProperties;

    public SubscriptionService(
            SubscriptionRepository subscriptionRepository,
            SubscriptionEntitlementRepository entitlementRepository,
            PaymentOrderRepository orderRepository,
            PlanService planService,
            QuotaService quotaService,
            OutboxService outboxService,
            AdminAuditLogRepository auditLogRepository,
            RazorpayProperties razorpayProperties) {
        this.subscriptionRepository = subscriptionRepository;
        this.entitlementRepository = entitlementRepository;
        this.orderRepository = orderRepository;
        this.planService = planService;
        this.quotaService = quotaService;
        this.outboxService = outboxService;
        this.auditLogRepository = auditLogRepository;
        this.razorpayProperties = razorpayProperties;
    }

    @Transactional
    public Subscription activateFromPaidOrder(PaymentOrder order) {
        PaymentOrder lockedOrder = orderRepository.findByIdForUpdate(order.getId()).orElse(order);
        if (lockedOrder.getStatus() != com.talentprep.payment.entity.enums.PaymentStatus.SUCCEEDED) {
            throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "ORDER_NOT_PAID",
                    "Cannot activate subscription for non-succeeded payment order " + lockedOrder.getId());
        }

        Optional<Subscription> existingByOrder = subscriptionRepository.findByPaymentOrderId(lockedOrder.getId());
        if (existingByOrder.isPresent()) {
            return existingByOrder.get();
        }

        Plan plan = planService.requirePlan(lockedOrder.getPlanCode());
        Instant now = Instant.now();
        Instant periodEnd = now.plus(plan.getDurationDays(), ChronoUnit.DAYS);

        expireOtherActiveSubscriptions(lockedOrder.getUserId(), now);

        long nextVersion = nextEntitlementVersion(lockedOrder.getUserId());
        Subscription subscription = Subscription.builder()
                .userId(lockedOrder.getUserId())
                .planId(plan.getId())
                .planCode(plan.getPlanCode())
                .source(SubscriptionSource.PAID)
                .status(SubscriptionStatus.ACTIVE)
                .paymentOrderId(lockedOrder.getId())
                .entitlementVersion(nextVersion)
                .currentPeriodStart(now)
                .currentPeriodEnd(periodEnd)
                .build();
        Subscription saved;
        try {
            saved = subscriptionRepository.saveAndFlush(subscription);
        } catch (DataIntegrityViolationException duplicateActivation) {
            return subscriptionRepository.findByPaymentOrderId(lockedOrder.getId())
                    .orElseThrow(() -> duplicateActivation);
        }

        upsertEntitlement(saved, plan, nextVersion);
        quotaService.syncQuotaLimitsAndPeriodForUser(lockedOrder.getUserId(), plan.getPlanCode(),
                planService.parseFeatureLimits(plan.getFeatureLimits()), now, periodEnd);

        outboxService.enqueueEntitlementEvent(new EntitlementOutboxPayload(
                "sub-act-" + lockedOrder.getId(),
                lockedOrder.getUserId(),
                "SUBSCRIPTION_ACTIVATED",
                saved.getId(),
                plan.getPlanCode(),
                SubscriptionStatus.ACTIVE,
                SubscriptionSource.PAID,
                nextVersion,
                now,
                periodEnd,
                lockedOrder.getId().toString()
        ));

        log.info("[SUBSCRIPTION] Activated {} for user {} via order {}", plan.getPlanCode(), lockedOrder.getUserId(), lockedOrder.getId());
        return saved;
    }

    @Transactional
    public Subscription grantByAdmin(UUID adminId, String adminEmail, AdminSubscriptionGrantRequest request) {
        Plan plan = planService.requirePlan(request.planCode());
        Instant now = Instant.now();
        Instant periodEnd = now.plus(request.durationDays(), ChronoUnit.DAYS);

        SubscriptionSource source = request.source() != null ? request.source() : SubscriptionSource.ADMIN_GRANTED;
        if (source == SubscriptionSource.PAID) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_GRANT_SOURCE",
                    "Admin grants must use ADMIN_GRANTED, PROMOTIONAL, or FREE_DEFAULT source.");
        }

        expireOtherActiveSubscriptions(request.userId(), now);

        long nextVersion = nextEntitlementVersion(request.userId());
        Subscription subscription = Subscription.builder()
                .userId(request.userId())
                .planId(plan.getId())
                .planCode(plan.getPlanCode())
                .source(source)
                .status(SubscriptionStatus.ACTIVE)
                .entitlementVersion(nextVersion)
                .grantedByAdminId(adminId)
                .grantReason(request.reason().trim())
                .currentPeriodStart(now)
                .currentPeriodEnd(periodEnd)
                .build();
        Subscription saved = subscriptionRepository.save(subscription);

        upsertEntitlement(saved, plan, nextVersion);
        quotaService.syncQuotaLimitsAndPeriodForUser(request.userId(), plan.getPlanCode(),
                planService.parseFeatureLimits(plan.getFeatureLimits()), now, periodEnd);

        outboxService.enqueueEntitlementEvent(new EntitlementOutboxPayload(
                UUID.randomUUID().toString(),
                request.userId(),
                "SUBSCRIPTION_ACTIVATED",
                saved.getId(),
                plan.getPlanCode(),
                SubscriptionStatus.ACTIVE,
                source,
                nextVersion,
                now,
                periodEnd,
                saved.getId().toString()
        ));

        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .targetUserId(request.userId())
                .action("GRANT_SUBSCRIPTION_" + plan.getPlanCode().name())
                .reason(request.reason().trim())
                .metadata(String.format("{\"subscriptionId\":\"%s\",\"durationDays\":%d,\"source\":\"%s\"}",
                        saved.getId(), request.durationDays(), source.name()))
                .build());

        return saved;
    }

    @Transactional
    public Subscription extendSubscription(UUID subscriptionId, UUID adminId, String adminEmail, AdminSubscriptionActionRequest request) {
        if (request.extendDays() == null || request.extendDays() < 1) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_EXTEND_DAYS", "extendDays must be >= 1");
        }
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "SUBSCRIPTION_NOT_FOUND",
                        "Subscription not found."));

        Instant base = sub.getCurrentPeriodEnd().isAfter(Instant.now()) ? sub.getCurrentPeriodEnd() : Instant.now();
        Instant newEnd = base.plus(request.extendDays(), ChronoUnit.DAYS);
        sub.setCurrentPeriodEnd(newEnd);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        long nextVersion = nextEntitlementVersion(sub.getUserId());
        sub.setEntitlementVersion(nextVersion);
        Subscription saved = subscriptionRepository.save(sub);

        Plan plan = planService.requirePlan(sub.getPlanCode());
        upsertEntitlement(saved, plan, nextVersion);
        quotaService.syncQuotaLimitsAndPeriodForUser(sub.getUserId(), sub.getPlanCode(),
                planService.parseFeatureLimits(plan.getFeatureLimits()), saved.getCurrentPeriodStart(), newEnd);

        outboxService.enqueueEntitlementEvent(new EntitlementOutboxPayload(
                UUID.randomUUID().toString(),
                sub.getUserId(),
                "SUBSCRIPTION_EXTENDED",
                saved.getId(),
                saved.getPlanCode(),
                SubscriptionStatus.ACTIVE,
                saved.getSource(),
                nextVersion,
                saved.getCurrentPeriodStart(),
                newEnd,
                saved.getId().toString()
        ));

        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .targetUserId(sub.getUserId())
                .action("EXTEND_SUBSCRIPTION")
                .reason(request.reason().trim())
                .metadata(String.format("{\"subscriptionId\":\"%s\",\"extendDays\":%d}", saved.getId(), request.extendDays()))
                .build());

        return saved;
    }

    @Transactional
    public Subscription revokeSubscription(UUID subscriptionId, UUID adminId, String adminEmail, String reason) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "SUBSCRIPTION_NOT_FOUND",
                        "Subscription not found."));

        Instant now = Instant.now();
        sub.setStatus(SubscriptionStatus.REVOKED);
        sub.setRevokedAt(now);
        long nextVersion = nextEntitlementVersion(sub.getUserId());
        sub.setEntitlementVersion(nextVersion);
        Subscription saved = subscriptionRepository.save(sub);

        downgradeEntitlementToFree(sub.getUserId(), nextVersion, now, "SUBSCRIPTION_REVOKED", saved.getId());

        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .targetUserId(sub.getUserId())
                .action("REVOKE_SUBSCRIPTION")
                .reason(reason)
                .metadata(String.format("{\"subscriptionId\":\"%s\",\"planCode\":\"%s\"}", saved.getId(), saved.getPlanCode()))
                .build());

        return saved;
    }

    @Transactional
    public void revokeByPaymentOrderIfActive(UUID paymentOrderId, UUID adminId, String adminEmail, String reason) {
        subscriptionRepository.findByPaymentOrderId(paymentOrderId).ifPresent(sub -> {
            if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
                revokeSubscription(sub.getId(), adminId, adminEmail, reason);
            }
        });
    }

    @Transactional
    public BillingOverviewResponse cancelMySubscription(UUID userId) {
        Subscription active = subscriptionRepository
                .findFirstByUserIdAndStatusOrderByCurrentPeriodEndDesc(userId, SubscriptionStatus.ACTIVE)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "NO_ACTIVE_SUBSCRIPTION",
                        "No active paid subscription found to cancel."));

        Instant now = Instant.now();
        active.setStatus(SubscriptionStatus.CANCELLED);
        active.setCancelledAt(now);
        long nextVersion = nextEntitlementVersion(userId);
        active.setEntitlementVersion(nextVersion);
        subscriptionRepository.save(active);

        downgradeEntitlementToFree(userId, nextVersion, now, "SUBSCRIPTION_REVOKED", active.getId());
        return getBillingOverview(userId);
    }

    @Transactional
    public int expireElapsedSubscriptions() {
        Instant now = Instant.now();
        List<Subscription> expiredList = subscriptionRepository.findTop100ByStatusAndCurrentPeriodEndBefore(
                SubscriptionStatus.ACTIVE, now);
        int count = 0;
        for (Subscription sub : expiredList) {
            sub.setStatus(SubscriptionStatus.EXPIRED);
            long nextVersion = nextEntitlementVersion(sub.getUserId());
            sub.setEntitlementVersion(nextVersion);
            subscriptionRepository.save(sub);

            downgradeEntitlementToFree(sub.getUserId(), nextVersion, now, "SUBSCRIPTION_EXPIRED", sub.getId());
            count++;
        }
        return count;
    }

    @Transactional
    public BillingOverviewResponse getBillingOverview(UUID userId) {
        EntitlementSnapshotResponse ent = getEffectiveEntitlement(userId);
        Plan plan = planService.requirePlan(ent.planCode());
        List<QuotaStatusItem> quotas = quotaService.getUserQuotaStatuses(userId);
        return new BillingOverviewResponse(
                userId,
                ent.planCode(),
                plan.getName(),
                ent.status(),
                ent.source(),
                ent.entitlementVersion(),
                ent.effectiveAt(),
                ent.expiresAt(),
                razorpayProperties.isTestMode(),
                ent.featureLimits(),
                quotas
        );
    }

    @Transactional(readOnly = true)
    public EntitlementSnapshotResponse getEffectiveEntitlement(UUID userId) {
        Instant now = Instant.now();
        Optional<SubscriptionEntitlement> opt = entitlementRepository.findByUserId(userId);
        if (opt.isPresent()) {
            SubscriptionEntitlement ent = opt.get();
            boolean active = ent.getStatus() == SubscriptionStatus.ACTIVE
                    && (ent.getExpiresAt() == null || ent.getExpiresAt().isAfter(now));
            if (active) {
                Map<String, Object> limits = planService.parseFeatureLimits(ent.getFeatureLimits());
                List<QuotaStatusItem> quotas = quotaService.getReadOnlyQuotaStatuses(
                        userId, ent.getPlanCode(), limits, ent.getEffectiveAt(), ent.getExpiresAt());
                return new EntitlementSnapshotResponse(
                        userId,
                        ent.getPlanCode(),
                        ent.getSource(),
                        ent.getStatus(),
                        ent.getEntitlementVersion(),
                        limits,
                        ent.getEffectiveAt(),
                        ent.getExpiresAt(),
                        quotas
                );
            }
        }
        Plan free = planService.requirePlan(PlanCode.FREE);
        Map<String, Object> freeLimits = planService.parseFeatureLimits(free.getFeatureLimits());
        LocalDate utcToday = LocalDate.now(ZoneOffset.UTC);
        Instant monthStart = utcToday.withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant monthEnd = utcToday.withDayOfMonth(1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<QuotaStatusItem> freeQuotas = quotaService.getReadOnlyQuotaStatuses(
                userId, PlanCode.FREE, freeLimits, monthStart, monthEnd);
        return new EntitlementSnapshotResponse(
                userId,
                PlanCode.FREE,
                SubscriptionSource.FREE_DEFAULT,
                SubscriptionStatus.ACTIVE,
                0L,
                freeLimits,
                monthStart,
                monthEnd,
                freeQuotas
        );
    }

    private void expireOtherActiveSubscriptions(UUID userId, Instant now) {
        List<Subscription> activeList = subscriptionRepository.findActiveByUserIdForUpdate(userId);
        for (Subscription existing : activeList) {
            existing.setStatus(SubscriptionStatus.EXPIRED);
            existing.setCurrentPeriodEnd(now);
            subscriptionRepository.save(existing);
        }
    }

    private long nextEntitlementVersion(UUID userId) {
        return entitlementRepository.findByUserId(userId)
                .map(e -> e.getEntitlementVersion() + 1)
                .orElse(1L);
    }

    private void upsertEntitlement(Subscription sub, Plan plan, long version) {
        SubscriptionEntitlement ent = entitlementRepository.findByUserIdForUpdate(sub.getUserId())
                .orElseGet(() -> SubscriptionEntitlement.builder().userId(sub.getUserId()).build());
        ent.setSubscriptionId(sub.getId());
        ent.setPlanCode(sub.getPlanCode());
        ent.setSource(sub.getSource());
        ent.setStatus(sub.getStatus());
        ent.setEntitlementVersion(version);
        ent.setFeatureLimits(plan.getFeatureLimits());
        ent.setEffectiveAt(sub.getCurrentPeriodStart());
        ent.setExpiresAt(sub.getCurrentPeriodEnd());
        entitlementRepository.save(ent);
    }

    private void downgradeEntitlementToFree(UUID userId, long version, Instant now, String eventType, UUID subscriptionId) {
        Plan free = planService.requirePlan(PlanCode.FREE);
        Instant freeEnd = now.plus(free.getDurationDays(), ChronoUnit.DAYS);
        SubscriptionEntitlement ent = entitlementRepository.findByUserIdForUpdate(userId)
                .orElseGet(() -> SubscriptionEntitlement.builder().userId(userId).build());
        ent.setSubscriptionId(null);
        ent.setPlanCode(PlanCode.FREE);
        ent.setSource(SubscriptionSource.FREE_DEFAULT);
        ent.setStatus(SubscriptionStatus.ACTIVE);
        ent.setEntitlementVersion(version);
        ent.setFeatureLimits(free.getFeatureLimits());
        ent.setEffectiveAt(now);
        ent.setExpiresAt(freeEnd);
        entitlementRepository.save(ent);

        Map<String, Object> limits = planService.parseFeatureLimits(free.getFeatureLimits());
        quotaService.syncQuotaLimitsAndPeriodForUser(userId, PlanCode.FREE, limits, now, freeEnd);

        outboxService.enqueueEntitlementEvent(new EntitlementOutboxPayload(
                UUID.randomUUID().toString(),
                userId,
                eventType,
                subscriptionId,
                PlanCode.FREE,
                SubscriptionStatus.ACTIVE,
                SubscriptionSource.FREE_DEFAULT,
                version,
                now,
                freeEnd,
                subscriptionId.toString()
        ));
    }
}
