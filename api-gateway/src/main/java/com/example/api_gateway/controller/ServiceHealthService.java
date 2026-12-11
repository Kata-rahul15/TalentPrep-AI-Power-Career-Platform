
package com.example.api_gateway.controller;

import com.example.api_gateway.dto.ServiceStatusDto;
import com.example.api_gateway.dto.ServiceWakeupState;
import com.example.api_gateway.dto.ServiceWakeupStatusResponse;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ServiceHealthService {

    private static final Logger log =
            LoggerFactory.getLogger(ServiceHealthService.class);

    public enum ServiceKey {
        GATEWAY("gateway"),
        AUTH("auth"),
        RESUME("resume"),
        INTERVIEW("interview"),
        PAYMENT("payment");

        private final String jsonKey;

        ServiceKey(String jsonKey) {
            this.jsonKey = jsonKey;
        }

        public String getJsonKey() {
            return jsonKey;
        }
    }

    @FunctionalInterface
    public interface HealthProbe {
        Mono<Boolean> check(String fullUrl);
    }

    private final Map<ServiceKey, ServiceTracker> trackers =
            new EnumMap<>(ServiceKey.class);

    private final HealthProbe healthProbe;
    private final Scheduler scheduler;
    private final Clock clock;

    private final long responseTimeoutMs;
    private final long maxMonitoringSeconds;
    private final long initialRetryDelayMs;
    private final long maxRetryDelayMs;
    private final double jitterRatio;

    private final Instant gatewayStartedAt;

    private final AtomicBoolean shuttingDown =
            new AtomicBoolean(false);

    @Autowired
    public ServiceHealthService(
            WebClient.Builder webClientBuilder,

            @Value("${AUTH_SERVICE_URL:http://localhost:8081}")
            String authUrl,

            @Value("${RESUME_SERVICE_URL:http://localhost:8082}")
            String resumeUrl,

            @Value("${INTERVIEW_SERVICE_URL:http://localhost:8083}")
            String interviewUrl,

            @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}")
            String paymentUrl,

            @Value("${wakeup.response-timeout-ms:15000}")
            long responseTimeoutMs,

            @Value("${wakeup.max-monitoring-seconds:540}")
            long maxMonitoringSeconds,

            @Value("${wakeup.initial-retry-delay-ms:3000}")
            long initialRetryDelayMs,

            @Value("${wakeup.max-retry-delay-ms:15000}")
            long maxRetryDelayMs,

            @Value("${wakeup.jitter-ratio:0.15}")
            double jitterRatio
    ) {
        this(
                createWebClientProbe(webClientBuilder.build()),
                Schedulers.parallel(),
                Clock.systemUTC(),
                authUrl,
                resumeUrl,
                interviewUrl,
                paymentUrl,
                responseTimeoutMs,
                maxMonitoringSeconds,
                initialRetryDelayMs,
                maxRetryDelayMs,
                jitterRatio
        );
    }

    // Backward-compatible constructor for existing tests.
    ServiceHealthService(
            HealthProbe healthProbe,
            Scheduler scheduler,
            Clock clock,
            String authUrl,
            String resumeUrl,
            String interviewUrl,
            long responseTimeoutMs,
            long maxMonitoringSeconds,
            long initialRetryDelayMs,
            long maxRetryDelayMs,
            double jitterRatio
    ) {
        this(
                healthProbe,
                scheduler,
                clock,
                authUrl,
                resumeUrl,
                interviewUrl,
                "http://localhost:8084",
                responseTimeoutMs,
                maxMonitoringSeconds,
                initialRetryDelayMs,
                maxRetryDelayMs,
                jitterRatio
        );
    }

    // Main constructor including Payment Service.
    ServiceHealthService(
            HealthProbe healthProbe,
            Scheduler scheduler,
            Clock clock,
            String authUrl,
            String resumeUrl,
            String interviewUrl,
            String paymentUrl,
            long responseTimeoutMs,
            long maxMonitoringSeconds,
            long initialRetryDelayMs,
            long maxRetryDelayMs,
            double jitterRatio
    ) {
        this.healthProbe = healthProbe;
        this.scheduler = scheduler;
        this.clock = clock;

        this.responseTimeoutMs =
                Math.max(100L, responseTimeoutMs);

        this.maxMonitoringSeconds =
                Math.max(1L, maxMonitoringSeconds);

        this.initialRetryDelayMs =
                Math.max(10L, initialRetryDelayMs);

        this.maxRetryDelayMs =
                Math.max(this.initialRetryDelayMs, maxRetryDelayMs);

        this.jitterRatio =
                Math.max(0.0, Math.min(0.5, jitterRatio));

        this.gatewayStartedAt = clock.instant();

        trackers.put(
                ServiceKey.AUTH,
                new ServiceTracker(
                        ServiceKey.AUTH,
                        buildUrl(authUrl, "/api/auth/health")
                )
        );

        trackers.put(
                ServiceKey.RESUME,
                new ServiceTracker(
                        ServiceKey.RESUME,
                        buildUrl(resumeUrl, "/health")
                )
        );

        trackers.put(
                ServiceKey.INTERVIEW,
                new ServiceTracker(
                        ServiceKey.INTERVIEW,
                        buildUrl(interviewUrl, "/health")
                )
        );

        // PAYMENT SERVICE HEALTH TRACKER
        trackers.put(
                ServiceKey.PAYMENT,
                new ServiceTracker(
                        ServiceKey.PAYMENT,
                        buildUrl(paymentUrl, "/health")
                )
        );
    }

    /**
     * Checks all downstream platform services.
     * This method performs a fresh health check for every service.
     */
    public Mono<List<Map<String, Object>>> checkPlatformServicesHealth() {

        List<Mono<Map<String, Object>>> probes = new ArrayList<>();

        probes.add(Mono.fromSupplier(() -> {
            Map<String, Object> gateway = new LinkedHashMap<>();

            gateway.put("service", "api-gateway");
            gateway.put("status", "UP");
            gateway.put("latencyMs", 0L);
            gateway.put("lastCheckedAt", clock.instant().toString());
            gateway.put("error", null);

            return gateway;
        }));

        for (ServiceKey key : new ServiceKey[]{
                ServiceKey.AUTH,
                ServiceKey.RESUME,
                ServiceKey.INTERVIEW,
                ServiceKey.PAYMENT
        }) {
            ServiceTracker tracker = trackers.get(key);

            long startNs = System.nanoTime();

            probes.add(
                    healthProbe.check(tracker.url)
                            .timeout(
                                    Duration.ofMillis(
                                            Math.min(responseTimeoutMs, 6000L)
                                    ),
                                    scheduler
                            )
                            .map(ok -> {
                                long latencyMs =
                                        (System.nanoTime() - startNs)
                                                / 1_000_000L;

                                Map<String, Object> row =
                                        new LinkedHashMap<>();

                                row.put("service", displayServiceName(key));
                                row.put(
                                        "status",
                                        Boolean.TRUE.equals(ok) ? "UP" : "DOWN"
                                );
                                row.put("latencyMs", latencyMs);
                                row.put(
                                        "lastCheckedAt",
                                        clock.instant().toString()
                                );
                                row.put(
                                        "error",
                                        Boolean.TRUE.equals(ok)
                                                ? null
                                                : "Unhealthy status response"
                                );

                                return row;
                            })
                            .onErrorResume(error -> {
                                long latencyMs =
                                        (System.nanoTime() - startNs)
                                                / 1_000_000L;

                                Map<String, Object> row =
                                        new LinkedHashMap<>();

                                row.put("service", displayServiceName(key));
                                row.put("status", "DOWN");
                                row.put("latencyMs", latencyMs);
                                row.put(
                                        "lastCheckedAt",
                                        clock.instant().toString()
                                );
                                row.put("error", summarizeError(error));

                                return Mono.just(row);
                            })
            );
        }

        return Mono.zip(
                probes,
                results -> {
                    List<Map<String, Object>> list =
                            new ArrayList<>(results.length);

                    for (Object result : results) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> map =
                                (Map<String, Object>) result;

                        list.add(map);
                    }

                    return list;
                }
        );
    }

    private static String displayServiceName(ServiceKey key) {
        return switch (key) {
            case GATEWAY -> "api-gateway";
            case AUTH -> "authentication-service";
            case RESUME -> "resume-rag-service";
            case INTERVIEW -> "interview-service";
            case PAYMENT -> "payment-service";
        };
    }

    private static HealthProbe createWebClientProbe(WebClient webClient) {
        return fullUrl -> webClient.get()
                .uri(fullUrl)
                .retrieve()
                .toBodilessEntity()
                .map(response ->
                        response.getStatusCode().is2xxSuccessful()
                );
    }

    private static String buildUrl(String baseUrl, String path) {
        String normalizedBase =
                baseUrl == null
                        ? ""
                        : baseUrl.trim().replaceAll("/+$", "");

        String normalizedPath =
                path.startsWith("/") ? path : "/" + path;

        return normalizedBase + normalizedPath;
    }

    /**
     * Starts asynchronous wake-up monitoring for all services
     * that are not READY or already WAKING.
     *
     * Includes:
     * AUTH, RESUME, INTERVIEW and PAYMENT.
     */
    public Mono<ServiceWakeupStatusResponse> startOrJoinWakeup() {

        return Mono.fromSupplier(() -> {

            if (shuttingDown.get()) {
                return buildStatusSnapshot();
            }

            for (ServiceKey key : new ServiceKey[]{
                    ServiceKey.AUTH,
                    ServiceKey.RESUME,
                    ServiceKey.INTERVIEW,
                    ServiceKey.PAYMENT
            }) {
                startServiceIfNeeded(trackers.get(key));
            }

            return buildStatusSnapshot();
        });
    }

    /**
     * Returns the current status without initiating health checks.
     */
    public Mono<ServiceWakeupStatusResponse> getStatusSnapshot() {
        return Mono.fromSupplier(this::buildStatusSnapshot);
    }

    private void startServiceIfNeeded(ServiceTracker tracker) {

        long generationToLaunch;

        synchronized (tracker) {

            if (tracker.state == ServiceWakeupState.READY
                    || tracker.state == ServiceWakeupState.WAKING) {
                return;
            }

            tracker.state = ServiceWakeupState.WAKING;
            tracker.attempts = 0;
            tracker.startedAt = clock.instant();
            tracker.lastError = null;
            tracker.generation++;

            generationToLaunch = tracker.generation;

            log.info(
                    "Starting async wake-up monitoring for {} ({})",
                    tracker.key.getJsonKey(),
                    tracker.url
            );
        }

        final long generation = generationToLaunch;

        AtomicBoolean initialCompletedSync =
                new AtomicBoolean(false);

        Disposable scheduled = scheduler.schedule(() -> {
            initialCompletedSync.set(true);
            executeProbe(tracker, generation);
        });

        if (!initialCompletedSync.get()) {
            tracker.replaceDisposable(scheduled);
        }
    }

    private void executeProbe(
            ServiceTracker tracker,
            long generation
    ) {

        if (shuttingDown.get()) {
            return;
        }

        synchronized (tracker) {

            if (tracker.generation != generation
                    || tracker.state != ServiceWakeupState.WAKING) {
                return;
            }

            tracker.attempts++;
            tracker.lastCheckedAt = clock.instant();
        }

        AtomicBoolean probeCompleted =
                new AtomicBoolean(false);

        Disposable probeSub = healthProbe.check(tracker.url)
                .timeout(
                        Duration.ofMillis(responseTimeoutMs),
                        scheduler
                )
                .subscribe(
                        isHealthy -> {
                            probeCompleted.set(true);

                            if (Boolean.TRUE.equals(isHealthy)) {
                                markReady(tracker, generation);
                            } else {
                                handleFailure(
                                        tracker,
                                        generation,
                                        "Unhealthy status response"
                                );
                            }
                        },
                        error -> {
                            probeCompleted.set(true);

                            handleFailure(
                                    tracker,
                                    generation,
                                    summarizeError(error)
                            );
                        }
                );

        if (!probeCompleted.get()) {
            tracker.replaceDisposable(probeSub);
        }
    }

    private void markReady(
            ServiceTracker tracker,
            long generation
    ) {

        synchronized (tracker) {

            if (tracker.generation != generation
                    || tracker.state == ServiceWakeupState.READY) {
                return;
            }

            tracker.state = ServiceWakeupState.READY;
            tracker.readyAt = clock.instant();
            tracker.lastError = null;

            tracker.clearDisposable();

            log.info(
                    "Service {} is READY after {} attempt(s)",
                    tracker.key.getJsonKey(),
                    tracker.attempts
            );
        }
    }

    private void handleFailure(
            ServiceTracker tracker,
            long generation,
            String reason
    ) {

        if (shuttingDown.get()) {
            return;
        }

        long delayMs;

        synchronized (tracker) {

            if (tracker.generation != generation
                    || tracker.state != ServiceWakeupState.WAKING) {
                return;
            }

            Instant now = clock.instant();

            long elapsedMs = Math.max(
                    0L,
                    Duration.between(tracker.startedAt, now).toMillis()
            );

            long maxMonitoringMs =
                    maxMonitoringSeconds * 1000L;

            if (elapsedMs >= maxMonitoringMs) {

                tracker.state = ServiceWakeupState.UNAVAILABLE;
                tracker.lastError = reason;
                tracker.clearDisposable();

                log.warn(
                        "Service {} marked UNAVAILABLE after {}ms ({} attempts): {}",
                        tracker.key.getJsonKey(),
                        elapsedMs,
                        tracker.attempts,
                        reason
                );

                return;
            }

            tracker.lastError = reason;

            long remainingMs = maxMonitoringMs - elapsedMs;

            delayMs = computeNextDelayMs(
                    tracker.attempts,
                    remainingMs
            );
        }

        AtomicBoolean retryCompletedSync =
                new AtomicBoolean(false);

        Disposable retrySub = scheduler.schedule(
                () -> {
                    retryCompletedSync.set(true);
                    executeProbe(tracker, generation);
                },
                delayMs,
                TimeUnit.MILLISECONDS
        );

        if (!retryCompletedSync.get()) {
            tracker.replaceDisposable(retrySub);
        }
    }

    private long computeNextDelayMs(
            int attempt,
            long remainingMs
    ) {

        int shift = Math.min(
                Math.max(attempt - 1, 0),
                10
        );

        long exponential = initialRetryDelayMs;

        for (int i = 0; i < shift; i++) {

            if (exponential >= maxRetryDelayMs) {
                exponential = maxRetryDelayMs;
                break;
            }

            exponential = Math.min(
                    maxRetryDelayMs,
                    exponential * 2L
            );
        }

        long withJitter = exponential;

        if (jitterRatio > 0.0) {

            long spread = Math.max(
                    1L,
                    Math.round(exponential * jitterRatio)
            );

            long offset = ThreadLocalRandom.current()
                    .nextLong(-spread, spread + 1L);

            long minFloor = Math.min(
                    1000L,
                    initialRetryDelayMs
            );

            withJitter = Math.max(
                    minFloor,
                    Math.min(
                            maxRetryDelayMs,
                            exponential + offset
                    )
            );
        }

        return Math.max(
                10L,
                Math.min(withJitter, remainingMs)
        );
    }

    private static String summarizeError(Throwable error) {

        if (error == null) {
            return "Health check failed";
        }

        if (error instanceof WebClientResponseException wcre) {
            return "HTTP " + wcre.getStatusCode().value();
        }

        String name = error.getClass().getSimpleName();

        if (name.contains("Timeout")) {
            return "Request timed out";
        }

        return name;
    }

    /**
     * Builds the complete platform readiness response.
     * Payment is included in every readiness calculation.
     */
    private ServiceWakeupStatusResponse buildStatusSnapshot() {

        ServiceStatusDto gatewayStatus = new ServiceStatusDto(
                ServiceWakeupState.READY,
                1,
                gatewayStartedAt,
                clock.instant(),
                gatewayStartedAt,
                null
        );

        ServiceStatusDto authStatus =
                trackers.get(ServiceKey.AUTH).toDto();

        ServiceStatusDto resumeStatus =
                trackers.get(ServiceKey.RESUME).toDto();

        ServiceStatusDto interviewStatus =
                trackers.get(ServiceKey.INTERVIEW).toDto();

        ServiceStatusDto paymentStatus =
                trackers.get(ServiceKey.PAYMENT).toDto();

        boolean authReady =
                authStatus.state() == ServiceWakeupState.READY;

        boolean resumeReady =
                resumeStatus.state() == ServiceWakeupState.READY;

        boolean interviewReady =
                interviewStatus.state() == ServiceWakeupState.READY;

        boolean paymentReady =
                paymentStatus.state() == ServiceWakeupState.READY;

        boolean allReady =
                authReady
                        && resumeReady
                        && interviewReady
                        && paymentReady;

        boolean monitoringActive =
                authStatus.state() == ServiceWakeupState.WAKING
                        || resumeStatus.state() == ServiceWakeupState.WAKING
                        || interviewStatus.state() == ServiceWakeupState.WAKING
                        || paymentStatus.state() == ServiceWakeupState.WAKING;

        Map<String, ServiceStatusDto> services =
                new LinkedHashMap<>();

        services.put(
                ServiceKey.GATEWAY.getJsonKey(),
                gatewayStatus
        );

        services.put(
                ServiceKey.AUTH.getJsonKey(),
                authStatus
        );

        services.put(
                ServiceKey.RESUME.getJsonKey(),
                resumeStatus
        );

        services.put(
                ServiceKey.INTERVIEW.getJsonKey(),
                interviewStatus
        );

        services.put(
                ServiceKey.PAYMENT.getJsonKey(),
                paymentStatus
        );

        return new ServiceWakeupStatusResponse(
                allReady ? "READY" : "STARTING",
                allReady,
                allReady,
                monitoringActive,
                maxMonitoringSeconds,
                "UP",
                toLegacyServiceLabel(authStatus.state()),
                toLegacyServiceLabel(resumeStatus.state()),
                toLegacyServiceLabel(interviewStatus.state()),
                toLegacyServiceLabel(paymentStatus.state()),
                services
        );
    }

    private static String toLegacyServiceLabel(
            ServiceWakeupState state
    ) {

        return switch (state) {
            case READY -> "UP";
            case UNAVAILABLE -> "UNAVAILABLE";
            case NOT_STARTED, WAKING -> "STARTING";
        };
    }

    @PreDestroy
    public void shutdown() {

        if (shuttingDown.compareAndSet(false, true)) {

            for (ServiceTracker tracker : trackers.values()) {

                Disposable active =
                        tracker.activeDisposable.getAndSet(null);

                if (active != null && !active.isDisposed()) {
                    active.dispose();
                }
            }

            log.info(
                    "Shut down ServiceHealthService background wake-up probes."
            );
        }
    }

    private static final class ServiceTracker {

        private final ServiceKey key;
        private final String url;

        private final AtomicReference<Disposable> activeDisposable =
                new AtomicReference<>();

        private ServiceWakeupState state =
                ServiceWakeupState.NOT_STARTED;

        private int attempts = 0;

        private Instant startedAt;
        private Instant lastCheckedAt;
        private Instant readyAt;

        private String lastError;

        private long generation = 0L;

        private ServiceTracker(
                ServiceKey key,
                String url
        ) {
            this.key = key;
            this.url = url;
        }

        private void replaceDisposable(Disposable next) {

            Disposable previous =
                    activeDisposable.getAndSet(next);

            if (previous != null
                    && previous != next
                    && !previous.isDisposed()) {
                previous.dispose();
            }
        }

        private void clearDisposable() {
            activeDisposable.set(null);
        }

        private synchronized ServiceStatusDto toDto() {

            return new ServiceStatusDto(
                    state,
                    attempts,
                    startedAt,
                    lastCheckedAt,
                    readyAt,
                    lastError
            );
        }
    }
}
