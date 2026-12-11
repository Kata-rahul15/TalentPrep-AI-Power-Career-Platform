package com.talentprep.payment;

import com.talentprep.payment.dto.internal.FinalizeQuotaRequest;
import com.talentprep.payment.dto.internal.QuotaReservationResponse;
import com.talentprep.payment.dto.internal.ReserveQuotaRequest;
import com.talentprep.payment.dto.request.AdminSubscriptionActionRequest;
import com.talentprep.payment.dto.request.AdminSubscriptionGrantRequest;
import com.talentprep.payment.entity.Subscription;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.SubscriptionRepository;
import com.talentprep.payment.service.QuotaService;
import com.talentprep.payment.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class QuotaAndSubscriptionIntegrationTest {

    @Autowired private QuotaService quotaService;
    @Autowired private SubscriptionService subscriptionService;
    @Autowired private SubscriptionRepository subscriptionRepository;

    @Test
    void freePlanEnforcesThreeResumesAndThreeInterviewsWithReleaseOnFailure() {
        UUID userId = UUID.randomUUID();

        // Reserve & consume 3 resume uploads
        for (int i = 1; i <= 3; i++) {
            QuotaReservationResponse res = quotaService.reserveQuota(new ReserveQuotaRequest(
                    userId, FeatureKey.RESUME_UPLOAD, "res-" + i, "resume-" + i));
            assertThat(res.status()).isEqualTo(QuotaReservationStatus.RESERVED);
            QuotaReservationResponse consumed = quotaService.consumeQuota(
                    new FinalizeQuotaRequest(res.reservationId(), "resume-" + i, null));
            assertThat(consumed.status()).isEqualTo(QuotaReservationStatus.CONSUMED);
            assertThat(consumed.remaining()).isEqualTo(3 - i);
        }

        // 4th upload rejected
        assertThatThrownBy(() -> quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.RESUME_UPLOAD, "res-4", null)))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("QUOTA_EXCEEDED");

        // Interviews: reserve 1, release on internal failure -> remaining stays 3
        QuotaReservationResponse intRes = quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.INTERVIEW_SESSION, "int-fail", null));
        QuotaReservationResponse released = quotaService.releaseQuota(
                new FinalizeQuotaRequest(intRes.reservationId(), null, "LLM timeout"));
        assertThat(released.status()).isEqualTo(QuotaReservationStatus.RELEASED);
        assertThat(released.remaining()).isEqualTo(3);

        // Idempotent retry of same key does not consume twice
        QuotaReservationResponse intOk1 = quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.INTERVIEW_SESSION, "int-ok-1", null));
        QuotaReservationResponse intOkDup = quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.INTERVIEW_SESSION, "int-ok-1", null));
        assertThat(intOkDup.reservationId()).isEqualTo(intOk1.reservationId());
        assertThat(intOkDup.remaining()).isEqualTo(2);
    }

    @Test
    void adminGrantExtendRevokeAndExpiration() {
        UUID userId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        Subscription granted = subscriptionService.grantByAdmin(adminId, "admin@talentprep.io",
                new AdminSubscriptionGrantRequest(userId, PlanCode.PRO_PLUS, 14,
                        SubscriptionSource.ADMIN_GRANTED, "LinkedIn public tester"));
        assertThat(granted.getPlanCode()).isEqualTo(PlanCode.PRO_PLUS);
        assertThat(granted.getSource()).isEqualTo(SubscriptionSource.ADMIN_GRANTED);

        // Quota limit immediately reflects PRO_PLUS = 50
        QuotaReservationResponse res = quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.INTERVIEW_SESSION, "pro-plus-1", null));
        assertThat(res.limit()).isEqualTo(50);
        assertThat(res.remaining()).isEqualTo(49);

        // Extend by 7 days
        Subscription extended = subscriptionService.extendSubscription(
                granted.getId(), adminId, "admin@talentprep.io",
                new AdminSubscriptionActionRequest(7, "Bonus week"));
        assertThat(extended.getCurrentPeriodEnd()).isAfter(granted.getCurrentPeriodEnd());

        // Expiration sweep downgrades expired subscriptions to FREE
        extended.setCurrentPeriodEnd(Instant.now().minus(1, ChronoUnit.HOURS));
        subscriptionRepository.save(extended);
        int expiredCount = subscriptionService.expireElapsedSubscriptions();
        assertThat(expiredCount).isGreaterThanOrEqualTo(1);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.FREE);
    }

    @Test
    void concurrentQuotaReservationsNeverExceedLimit() throws Exception {
        UUID userId = UUID.randomUUID();
        // Initialize current period quota row
        quotaService.getUserQuotaStatuses(userId);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    quotaService.reserveQuota(new ReserveQuotaRequest(
                            userId, FeatureKey.RESUME_UPLOAD, "conc-" + idx, null));
                    succeeded.incrementAndGet();
                } catch (PaymentException ex) {
                    if ("QUOTA_EXCEEDED".equals(ex.getErrorCode())) {
                        rejected.incrementAndGet();
                    } else {
                        throw ex;
                    }
                }
                return null;
            });
        }

        List<Future<Void>> futures = pool.invokeAll(tasks);
        for (Future<Void> f : futures) f.get();
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(3);
        assertThat(rejected.get()).isEqualTo(3);
    }

    @Test
    void concurrentFirstTimeReservationsForBrandNewFreeUserNeverExceedThree() throws Exception {
        UUID brandNewUserId = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    quotaService.reserveQuota(new ReserveQuotaRequest(
                            brandNewUserId, FeatureKey.INTERVIEW_SESSION, "first-conc-" + idx, null));
                    succeeded.incrementAndGet();
                } catch (PaymentException ex) {
                    if ("QUOTA_EXCEEDED".equals(ex.getErrorCode())) {
                        rejected.incrementAndGet();
                    } else {
                        throw ex;
                    }
                }
                return null;
            });
        }

        List<Future<Void>> futures = pool.invokeAll(tasks);
        for (Future<Void> f : futures) f.get();
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(3);
        assertThat(rejected.get()).isEqualTo(3);
    }

    @Test
    void proAndProPlusPlansEnforceTenAndFiftyLimitsAndDowngradeRevertsToFree() {
        UUID proUser = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        subscriptionService.grantByAdmin(adminId, "admin@talentprep.io",
                new AdminSubscriptionGrantRequest(proUser, PlanCode.PRO, 30,
                        SubscriptionSource.ADMIN_GRANTED, "Pro tier test"));

        // Pro allows 10 resume analyses and 10 interviews
        for (int i = 1; i <= 10; i++) {
            QuotaReservationResponse res = quotaService.reserveQuota(new ReserveQuotaRequest(
                    proUser, FeatureKey.RESUME_UPLOAD, "pro-res-" + i, null));
            quotaService.consumeQuota(new FinalizeQuotaRequest(res.reservationId(), "r-" + i, null));
        }
        assertThatThrownBy(() -> quotaService.reserveQuota(new ReserveQuotaRequest(
                proUser, FeatureKey.RESUME_UPLOAD, "pro-res-11", null)))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("QUOTA_EXCEEDED");

        for (int i = 1; i <= 10; i++) {
            QuotaReservationResponse res = quotaService.reserveQuota(new ReserveQuotaRequest(
                    proUser, FeatureKey.INTERVIEW_SESSION, "pro-int-" + i, null));
            quotaService.consumeQuota(new FinalizeQuotaRequest(res.reservationId(), "i-" + i, null));
        }
        assertThatThrownBy(() -> quotaService.reserveQuota(new ReserveQuotaRequest(
                proUser, FeatureKey.INTERVIEW_SESSION, "pro-int-11", null)))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("QUOTA_EXCEEDED");

        // Pro Plus allows 50 resume analyses and 50 interviews
        UUID proPlusUser = UUID.randomUUID();
        subscriptionService.grantByAdmin(adminId, "admin@talentprep.io",
                new AdminSubscriptionGrantRequest(proPlusUser, PlanCode.PRO_PLUS, 30,
                        SubscriptionSource.ADMIN_GRANTED, "Pro Plus tier test"));
        for (int i = 1; i <= 50; i++) {
            QuotaReservationResponse res = quotaService.reserveQuota(new ReserveQuotaRequest(
                    proPlusUser, FeatureKey.RESUME_UPLOAD, "pp-res-" + i, null));
            quotaService.consumeQuota(new FinalizeQuotaRequest(res.reservationId(), "ppr-" + i, null));
        }
        assertThatThrownBy(() -> quotaService.reserveQuota(new ReserveQuotaRequest(
                proPlusUser, FeatureKey.RESUME_UPLOAD, "pp-res-51", null)))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("QUOTA_EXCEEDED");

        // Upgrade Free user -> Pro updates remaining quota immediately
        UUID upgradedUser = UUID.randomUUID();
        for (int i = 1; i <= 3; i++) {
            QuotaReservationResponse r = quotaService.reserveQuota(new ReserveQuotaRequest(
                    upgradedUser, FeatureKey.RESUME_UPLOAD, "upg-" + i, null));
            quotaService.consumeQuota(new FinalizeQuotaRequest(r.reservationId(), "u-" + i, null));
        }
        Subscription proSub = subscriptionService.grantByAdmin(adminId, "admin@talentprep.io",
                new AdminSubscriptionGrantRequest(upgradedUser, PlanCode.PRO, 30,
                        SubscriptionSource.ADMIN_GRANTED, "Upgrade from Free"));
        QuotaReservationResponse fourthAfterUpgrade = quotaService.reserveQuota(new ReserveQuotaRequest(
                upgradedUser, FeatureKey.RESUME_UPLOAD, "upg-4", null));
        assertThat(fourthAfterUpgrade.limit()).isEqualTo(10);
        assertThat(fourthAfterUpgrade.remaining()).isEqualTo(6);

        // Revoke back to Free -> remaining becomes 0 because consumed(3) + reserved(1) >= 3
        subscriptionService.revokeSubscription(proSub.getId(), adminId, "admin@talentprep.io", "Downgrade test");
        assertThat(subscriptionService.getEffectiveEntitlement(upgradedUser).planCode()).isEqualTo(PlanCode.FREE);
        assertThatThrownBy(() -> quotaService.reserveQuota(new ReserveQuotaRequest(
                upgradedUser, FeatureKey.RESUME_UPLOAD, "after-downgrade", null)))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("QUOTA_EXCEEDED");
    }
}
