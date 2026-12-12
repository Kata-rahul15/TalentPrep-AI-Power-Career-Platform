package com.talentprep.payment;

import com.talentprep.payment.config.PaymentSeedInitializer;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.PlatformSetting;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.job.BillingScheduledJobs;
import com.talentprep.payment.job.StartupRecoveryHealthIndicator;
import com.talentprep.payment.repository.ModelPricingRepository;
import com.talentprep.payment.repository.PlanRepository;
import com.talentprep.payment.repository.PlatformSettingRepository;
import com.talentprep.payment.service.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class FlywayBaselineAndStartupOptimizationTest {

    @Autowired private DataSource dataSource;
    @Autowired private Flyway flyway;
    @Autowired private PaymentSeedInitializer seedInitializer;
    @Autowired private PlanRepository planRepository;
    @Autowired private ModelPricingRepository pricingRepository;
    @Autowired private PlatformSettingRepository settingRepository;
    @Autowired private WebApplicationContext webApplicationContext;

    @Test
    void freshDatabaseMigratesAllV1ThroughV5CleanlyAndValidates() {
        var info = flyway.info();
        var sqlMigrations = java.util.Arrays.stream(info.applied())
                .filter(m -> m.getVersion() != null)
                .toList();
        assertThat(sqlMigrations).hasSize(5);
        assertThat(sqlMigrations.get(4).getVersion().getVersion()).isEqualTo("5");
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    void existingHibernateSchemaIsSafelyBaselinedAtV4AndReconciledByV5WithoutDataLoss() throws Exception {
        String dbUrl = "jdbc:h2:mem:baseline_sim_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";
        org.springframework.jdbc.datasource.SingleConnectionDataSource testDs =
                new org.springframework.jdbc.datasource.SingleConnectionDataSource(dbUrl, "sa", "", true);
        try {

        // 1. Simulate existing Supabase schema created by Hibernate ddl-auto=update (no flyway_schema_history,
        // missing idx_* indexes, stale webhook_events_processing_status_check without 'PROCESSING', and live data).
        try (Connection conn = testDs.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("CREATE SCHEMA IF NOT EXISTS payment");
            st.execute("SET SCHEMA payment");
            st.execute("""
                    CREATE TABLE plans (
                        id UUID PRIMARY KEY, plan_code VARCHAR(50) NOT NULL UNIQUE, name VARCHAR(120) NOT NULL,
                        description TEXT, amount_minor BIGINT NOT NULL, currency VARCHAR(10) NOT NULL,
                        billing_interval VARCHAR(30) NOT NULL, duration_days INT NOT NULL,
                        feature_limits TEXT NOT NULL, active BOOLEAN NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    INSERT INTO plans VALUES (
                        '11111111-1111-1111-1111-111111111101', 'FREE', 'Existing Free Plan', 'Preserved row',
                        0, 'INR', 'MONTHLY', 30, '{}', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                    )""");
            st.execute("""
                    CREATE TABLE billing_profiles (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL UNIQUE, email VARCHAR(255),
                        default_provider VARCHAR(30) NOT NULL, billing_country VARCHAR(10) NOT NULL,
                        currency VARCHAR(10) NOT NULL, is_demo_account BOOLEAN NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE payment_orders (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL, plan_id UUID NOT NULL, plan_code VARCHAR(50) NOT NULL,
                        provider VARCHAR(30) NOT NULL, provider_order_id VARCHAR(150), receipt VARCHAR(80),
                        provider_call_attempted BOOLEAN NOT NULL DEFAULT FALSE, idempotency_key VARCHAR(150) NOT NULL,
                        amount_minor BIGINT NOT NULL, currency VARCHAR(10) NOT NULL, payment_mode VARCHAR(20) NOT NULL,
                        status VARCHAR(30) NOT NULL, request_hash VARCHAR(128) NOT NULL, checkout_payload TEXT,
                        failure_code VARCHAR(100), failure_message TEXT, expires_at TIMESTAMP WITH TIME ZONE,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE payment_transactions (
                        id UUID PRIMARY KEY, payment_order_id UUID NOT NULL, user_id UUID NOT NULL,
                        provider VARCHAR(30) NOT NULL, provider_payment_id VARCHAR(150), provider_signature VARCHAR(255),
                        status VARCHAR(30) NOT NULL, refund_status VARCHAR(30) NOT NULL, amount_minor BIGINT NOT NULL,
                        refunded_amount_minor BIGINT NOT NULL, currency VARCHAR(10) NOT NULL, payment_mode VARCHAR(20) NOT NULL,
                        provider_refund_id VARCHAR(150), failure_code VARCHAR(100), failure_message TEXT,
                        paid_at TIMESTAMP WITH TIME ZONE, refunded_at TIMESTAMP WITH TIME ZONE,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE subscriptions (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL, plan_id UUID NOT NULL, plan_code VARCHAR(50) NOT NULL,
                        source VARCHAR(30) NOT NULL, status VARCHAR(30) NOT NULL, payment_order_id UUID UNIQUE,
                        entitlement_version BIGINT NOT NULL, granted_by_admin_id UUID, grant_reason TEXT,
                        current_period_start TIMESTAMP WITH TIME ZONE NOT NULL, current_period_end TIMESTAMP WITH TIME ZONE NOT NULL,
                        cancelled_at TIMESTAMP WITH TIME ZONE, revoked_at TIMESTAMP WITH TIME ZONE,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE subscription_entitlements (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL UNIQUE, subscription_id UUID,
                        plan_code VARCHAR(50) NOT NULL, source VARCHAR(30) NOT NULL, status VARCHAR(30) NOT NULL,
                        entitlement_version BIGINT NOT NULL, feature_limits TEXT NOT NULL,
                        effective_at TIMESTAMP WITH TIME ZONE NOT NULL, expires_at TIMESTAMP WITH TIME ZONE,
                        updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE quota_usage (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL, feature_key VARCHAR(60) NOT NULL,
                        plan_code VARCHAR(50) NOT NULL, period_start TIMESTAMP WITH TIME ZONE NOT NULL,
                        period_end TIMESTAMP WITH TIME ZONE NOT NULL, limit_count INT NOT NULL,
                        reserved_count INT NOT NULL, consumed_count INT NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE quota_reservations (
                        id UUID PRIMARY KEY, quota_usage_id UUID NOT NULL, user_id UUID NOT NULL,
                        feature_key VARCHAR(60) NOT NULL, idempotency_key VARCHAR(150) NOT NULL,
                        resource_reference_id VARCHAR(150), status VARCHAR(30) NOT NULL, failure_reason TEXT,
                        expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE credit_ledger (
                        id UUID PRIMARY KEY, user_id UUID NOT NULL, entry_type VARCHAR(40) NOT NULL,
                        amount BIGINT NOT NULL, reference_type VARCHAR(50) NOT NULL, reference_id VARCHAR(150) NOT NULL,
                        idempotency_key VARCHAR(150) NOT NULL UNIQUE, description TEXT,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE model_pricing (
                        id UUID PRIMARY KEY, provider VARCHAR(50) NOT NULL, model VARCHAR(120) NOT NULL,
                        pricing_version VARCHAR(50) NOT NULL, input_rate_per_million NUMERIC(18,8) NOT NULL,
                        output_rate_per_million NUMERIC(18,8) NOT NULL, cached_input_rate_per_million NUMERIC(18,8) NOT NULL,
                        currency VARCHAR(10) NOT NULL, effective_from TIMESTAMP WITH TIME ZONE NOT NULL,
                        effective_to TIMESTAMP WITH TIME ZONE, active BOOLEAN NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE ai_usage_records (
                        id UUID PRIMARY KEY, usage_id VARCHAR(150) NOT NULL UNIQUE, user_id UUID NOT NULL,
                        source_service VARCHAR(60) NOT NULL, feature_name VARCHAR(80) NOT NULL,
                        operation_name VARCHAR(80) NOT NULL, request_id VARCHAR(150), session_id VARCHAR(150),
                        interview_id VARCHAR(150), answer_id VARCHAR(150), question_id VARCHAR(150),
                        evaluation_task_id VARCHAR(150), resume_id VARCHAR(150), provider VARCHAR(50) NOT NULL,
                        model VARCHAR(120) NOT NULL, input_tokens BIGINT NOT NULL, output_tokens BIGINT NOT NULL,
                        cached_input_tokens BIGINT NOT NULL, other_tokens BIGINT NOT NULL, total_tokens BIGINT NOT NULL,
                        token_breakdown TEXT, call_succeeded BOOLEAN NOT NULL, input_cost NUMERIC(18,8),
                        output_cost NUMERIC(18,8), cached_input_cost NUMERIC(18,8), other_cost NUMERIC(18,8),
                        cost_amount NUMERIC(18,8), cost_currency VARCHAR(10), pricing_version VARCHAR(50),
                        cost_status VARCHAR(30) NOT NULL, calculation_status VARCHAR(30) NOT NULL,
                        calculation_timestamp TIMESTAMP WITH TIME ZONE, request_duration_ms BIGINT,
                        metadata_source VARCHAR(40), batch_id VARCHAR(100), batch_status VARCHAR(30) NOT NULL,
                        ledger_posted BOOLEAN NOT NULL, usage_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE ai_usage_daily_aggregates (
                        id UUID PRIMARY KEY, usage_date DATE NOT NULL, user_id UUID,
                        source_service VARCHAR(60) NOT NULL, provider VARCHAR(50) NOT NULL, model VARCHAR(120) NOT NULL,
                        total_requests BIGINT NOT NULL, total_input_tokens BIGINT NOT NULL,
                        total_output_tokens BIGINT NOT NULL, total_cached_input_tokens BIGINT NOT NULL,
                        total_cost_amount NUMERIC(18,8) NOT NULL, cost_currency VARCHAR(10) NOT NULL,
                        updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE webhook_events (
                        id UUID PRIMARY KEY, provider VARCHAR(30) NOT NULL, provider_event_id VARCHAR(150) NOT NULL,
                        event_type VARCHAR(100) NOT NULL, payload_hash VARCHAR(128) NOT NULL, raw_payload TEXT NOT NULL,
                        processing_status VARCHAR(30) NOT NULL, attempts INT NOT NULL,
                        next_attempt_at TIMESTAMP WITH TIME ZONE, processing_started_at TIMESTAMP WITH TIME ZONE,
                        processing_lease_until TIMESTAMP WITH TIME ZONE, locked_by VARCHAR(120),
                        received_at TIMESTAMP WITH TIME ZONE NOT NULL, processed_at TIMESTAMP WITH TIME ZONE, last_error TEXT,
                        CONSTRAINT webhook_events_processing_status_check
                            CHECK (processing_status IN ('RECEIVED', 'PROCESSED', 'DUPLICATE', 'RETRY_SCHEDULED', 'FAILED', 'IGNORED'))
                    )""");
            st.execute("""
                    CREATE TABLE outbox_events (
                        id UUID PRIMARY KEY, event_id VARCHAR(150) NOT NULL UNIQUE, aggregate_type VARCHAR(60) NOT NULL,
                        aggregate_id VARCHAR(150) NOT NULL, event_type VARCHAR(80) NOT NULL,
                        target_service VARCHAR(60) NOT NULL, payload TEXT NOT NULL, status VARCHAR(30) NOT NULL,
                        attempts INT NOT NULL, next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        last_error TEXT, created_at TIMESTAMP WITH TIME ZONE NOT NULL, processed_at TIMESTAMP WITH TIME ZONE
                    )""");
            st.execute("""
                    CREATE TABLE scheduled_job_executions (
                        id UUID PRIMARY KEY, job_name VARCHAR(80) NOT NULL, execution_key VARCHAR(150) NOT NULL,
                        status VARCHAR(30) NOT NULL, locked_by VARCHAR(120), lease_until TIMESTAMP WITH TIME ZONE,
                        started_at TIMESTAMP WITH TIME ZONE NOT NULL, completed_at TIMESTAMP WITH TIME ZONE,
                        attempts INT NOT NULL, processed_count INT NOT NULL, error_message TEXT
                    )""");
            st.execute("""
                    CREATE TABLE admin_audit_logs (
                        id UUID PRIMARY KEY, admin_user_id UUID NOT NULL, admin_email VARCHAR(255),
                        target_user_id UUID, action VARCHAR(80) NOT NULL, reason TEXT NOT NULL,
                        metadata TEXT, created_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE platform_settings (
                        setting_key VARCHAR(100) PRIMARY KEY, setting_value TEXT NOT NULL,
                        description TEXT, updated_by_admin_id UUID, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE usage_batches (
                        id UUID PRIMARY KEY, batch_id VARCHAR(100) NOT NULL UNIQUE, source_service VARCHAR(60) NOT NULL,
                        status VARCHAR(30) NOT NULL, record_count INT NOT NULL, successful_records INT NOT NULL,
                        failed_records INT NOT NULL, attempts INT NOT NULL, max_attempts INT NOT NULL,
                        scheduled_at TIMESTAMP WITH TIME ZONE NOT NULL, next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        started_at TIMESTAMP WITH TIME ZONE, completed_at TIMESTAMP WITH TIME ZONE,
                        duration_ms BIGINT, locked_by VARCHAR(120), lease_until TIMESTAMP WITH TIME ZONE,
                        last_error TEXT, created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE usage_batch_items (
                        id UUID PRIMARY KEY, batch_id VARCHAR(100) NOT NULL, usage_id VARCHAR(150) NOT NULL UNIQUE,
                        processing_status VARCHAR(30) NOT NULL, error_message TEXT,
                        processed_at TIMESTAMP WITH TIME ZONE, created_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE ai_cost_ledger (
                        id UUID PRIMARY KEY, usage_id VARCHAR(150) NOT NULL UNIQUE, batch_id VARCHAR(100) NOT NULL,
                        user_id UUID NOT NULL, source_service VARCHAR(60) NOT NULL, feature_name VARCHAR(80) NOT NULL,
                        operation_name VARCHAR(80) NOT NULL, provider VARCHAR(50) NOT NULL, model VARCHAR(120) NOT NULL,
                        input_tokens BIGINT NOT NULL, output_tokens BIGINT NOT NULL, cached_input_tokens BIGINT NOT NULL,
                        other_tokens BIGINT NOT NULL, total_tokens BIGINT NOT NULL, input_cost NUMERIC(18,8),
                        output_cost NUMERIC(18,8), cached_input_cost NUMERIC(18,8), other_cost NUMERIC(18,8),
                        total_cost NUMERIC(18,8), currency VARCHAR(10), pricing_version VARCHAR(50),
                        ledger_status VARCHAR(30) NOT NULL, usage_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
                        posted_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )""");
        }

        // 2. Run Flyway with baseline-on-migrate=true, baseline-version=4, validate-on-migrate=true
        Flyway baselineFlyway = Flyway.configure()
                .dataSource(testDs)
                .schemas("payment")
                .defaultSchema("payment")
                .baselineOnMigrate(true)
                .baselineVersion("4")
                .validateOnMigrate(true)
                .locations("classpath:db/migration")
                .load();

        var result = baselineFlyway.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(1);
        assertThat(result.targetSchemaVersion).isEqualTo("5");
        assertThat(baselineFlyway.validateWithResult().validationSuccessful).isTrue();

        // 3. Verify existing data preserved, 'PROCESSING' now permitted, and missing idx_* indexes created
        try (Connection conn = testDs.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("SET SCHEMA payment");
            try (ResultSet rs = st.executeQuery("SELECT name FROM plans WHERE plan_code = 'FREE'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("Existing Free Plan");
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO webhook_events (id, provider, provider_event_id, event_type, payload_hash, raw_payload, processing_status, attempts, received_at)
                    VALUES (?, 'RAZORPAY', 'evt_proc_test', 'payment.captured', 'hash', '{}', 'PROCESSING', 0, CURRENT_TIMESTAMP)
                    """)) {
                ps.setObject(1, UUID.randomUUID());
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES WHERE LOWER(TABLE_SCHEMA) = 'payment' AND LOWER(INDEX_NAME) LIKE 'idx_%'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(24);
            }
        }
        } finally {
            testDs.destroy();
        }
    }

    @Test
    void seedInitializerIsIdempotentAndPreservesExistingValues() {
        Plan free = planRepository.findByPlanCode(PlanCode.FREE).orElseThrow();
        String originalName = free.getName();
        free.setName("Customized Free Plan");
        planRepository.saveAndFlush(free);

        PlatformSetting reg = settingRepository.findById("registrationEnabled").orElseThrow();
        String originalReg = reg.getSettingValue();
        reg.setSettingValue("false");
        settingRepository.saveAndFlush(reg);

        try {
            seedInitializer.run(new DefaultApplicationArguments());
            seedInitializer.run(new DefaultApplicationArguments());

            assertThat(planRepository.count()).isEqualTo(3);
            assertThat(pricingRepository.count()).isEqualTo(3);
            assertThat(settingRepository.count()).isEqualTo(4);
            assertThat(planRepository.findByPlanCode(PlanCode.FREE).orElseThrow().getName())
                    .isEqualTo("Customized Free Plan");
            assertThat(settingRepository.findById("registrationEnabled").orElseThrow().getSettingValue())
                    .isEqualTo("false");
        } finally {
            free.setName(originalName);
            planRepository.saveAndFlush(free);
            reg.setSettingValue(originalReg);
            settingRepository.saveAndFlush(reg);
        }
    }

    @Test
    void asyncStartupRecoveryCoordinatesWithScheduledJobsAndReadinessIndicator() throws Exception {
        ScheduledJobService jobService = mock(ScheduledJobService.class);
        OutboxService outboxService = mock(OutboxService.class);
        UsageIngestionService usageService = mock(UsageIngestionService.class);
        UsageJobSchedulingService usageScheduling = mock(UsageJobSchedulingService.class);
        ReconciliationService reconciliationService = mock(ReconciliationService.class);
        SubscriptionService subscriptionService = mock(SubscriptionService.class);
        PaymentWebhookService webhookService = mock(PaymentWebhookService.class);
        QuotaService quotaService = mock(QuotaService.class);

        CountDownLatch sweepStarted = new CountDownLatch(1);
        CountDownLatch allowSweepToFinish = new CountDownLatch(1);
        AtomicBoolean scheduledRanDuringSweep = new AtomicBoolean(false);

        when(jobService.runWithLease(anyString(), anyString(), any())).thenAnswer(inv -> {
            String jobName = inv.getArgument(0);
            if ("STARTUP_OUTBOX_RECOVERY".equals(jobName)) {
                sweepStarted.countDown();
                allowSweepToFinish.await(5, TimeUnit.SECONDS);
            } else if ("OUTBOX_DELIVERY".equals(jobName)) {
                scheduledRanDuringSweep.set(true);
            }
            return true;
        });

        BillingScheduledJobs jobs = new BillingScheduledJobs(
                jobService, outboxService, usageService, usageScheduling,
                reconciliationService, subscriptionService, webhookService, quotaService);
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<BillingScheduledJobs> jobsProvider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(jobsProvider.getIfAvailable()).thenReturn(jobs);
        StartupRecoveryHealthIndicator indicator = new StartupRecoveryHealthIndicator(jobsProvider);

        try {
            assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);

            // Triggers asynchronously without blocking caller
            jobs.recoverOnStartup();
            assertThat(sweepStarted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(jobs.isStartupRecoveryInProgress()).isTrue();
            assertThat(jobs.isStartupRecoveryCompleted()).isFalse();
            assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);

            // Normal scheduled worker tick must skip while startup sweep is active
            jobs.deliverOutboxEvents();
            assertThat(scheduledRanDuringSweep.get()).isFalse();

            // Let sweep finish -> readiness flips UP and scheduled workers resume
            allowSweepToFinish.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!jobs.isStartupRecoveryCompleted() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }

            assertThat(jobs.isStartupRecoveryCompleted()).isTrue();
            assertThat(jobs.isStartupRecoveryInProgress()).isFalse();
            assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);

            jobs.deliverOutboxEvents();
            assertThat(scheduledRanDuringSweep.get()).isTrue();
            verify(jobService, times(5)).runWithLease(startsWith("STARTUP_"), anyString(), any());
        } finally {
            allowSweepToFinish.countDown();
            jobs.shutdownRecoveryExecutor();
        }
    }

    @Test
    void healthAndActuatorEndpointsPreserveLivenessAndDoNotExposeStartupEndpoint() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // In test profile jobs.enabled=false, so /health/ready reports UP immediately
        mockMvc.perform(get("/health/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // Startup endpoint must NOT be publicly exposed
        int startupStatus = mockMvc.perform(get("/actuator/startup")).andReturn().getResponse().getStatus();
        assertThat(startupStatus).isIn(HttpStatus.NOT_FOUND.value(), HttpStatus.INTERNAL_SERVER_ERROR.value());
    }
}
