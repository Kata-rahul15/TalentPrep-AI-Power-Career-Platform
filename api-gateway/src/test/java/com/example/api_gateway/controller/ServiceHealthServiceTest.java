package com.example.api_gateway.controller;

import com.example.api_gateway.dto.ServiceWakeupState;
import com.example.api_gateway.dto.ServiceWakeupStatusResponse;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ServiceHealthServiceTest {

    private static final String AUTH_URL = "http://auth.local:8081";
    private static final String RESUME_URL = "http://resume.local:8082";
    private static final String INTERVIEW_URL = "https://interview-service-0n46.onrender.com";

    private static final class MutableClock extends Clock {
        private Instant current = Instant.parse("2026-11-29T18:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }
    }

    @Test
    void testGetStatusSnapshotIsReadOnlyAndIncludesAllFourServices() {
        AtomicInteger calls = new AtomicInteger();
        VirtualTimeScheduler scheduler = VirtualTimeScheduler.create();
        MutableClock clock = new MutableClock();

        ServiceHealthService service = new ServiceHealthService(
                url -> {
                    calls.incrementAndGet();
                    return Mono.just(true);
                },
                scheduler,
                clock,
                AUTH_URL,
                RESUME_URL,
                INTERVIEW_URL,
                15000,
                540,
                3000,
                15000,
                0.0
        );

        ServiceWakeupStatusResponse snapshot = service.getStatusSnapshot().block();
        assertNotNull(snapshot);
        assertEquals(0, calls.get(), "GET status must not trigger any downstream health probes");
        assertEquals("STARTING", snapshot.status());
        assertFalse(snapshot.ready());
        assertFalse(snapshot.allReady());
        assertFalse(snapshot.monitoringActive());
        assertEquals("UP", snapshot.gatewayService());
        assertEquals("STARTING", snapshot.authService());
        assertEquals("STARTING", snapshot.resumeService());
        assertEquals("STARTING", snapshot.interviewService());
        assertEquals(ServiceWakeupState.READY, snapshot.services().get("gateway").state());
        assertEquals(ServiceWakeupState.NOT_STARTED, snapshot.services().get("auth").state());
        assertEquals(ServiceWakeupState.NOT_STARTED, snapshot.services().get("resume").state());
        assertEquals(ServiceWakeupState.NOT_STARTED, snapshot.services().get("interview").state());
    }

    @Test
    void testWakeupReturnsPromptlyAndMultipleRequestsJoinSingleCycle() {
        Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
        VirtualTimeScheduler scheduler = VirtualTimeScheduler.create();
        MutableClock clock = new MutableClock();

        ServiceHealthService service = new ServiceHealthService(
                url -> Mono.defer(() -> {
                    counts.computeIfAbsent(url, k -> new AtomicInteger()).incrementAndGet();
                    return Mono.never();
                }),
                scheduler,
                clock,
                AUTH_URL,
                RESUME_URL,
                INTERVIEW_URL,
                15000,
                540,
                3000,
                15000,
                0.0
        );

        ServiceWakeupStatusResponse first = service.startOrJoinWakeup().block();
        ServiceWakeupStatusResponse second = service.startOrJoinWakeup().block();
        assertNotNull(first);
        assertNotNull(second);
        assertFalse(first.allReady());
        assertTrue(first.monitoringActive());

        // Trigger the initial scheduled probes without advancing past timeout
        scheduler.advanceTimeBy(Duration.ofMillis(1));

        assertEquals(1, counts.get(AUTH_URL + "/api/auth/health").get());
        assertEquals(1, counts.get(RESUME_URL + "/health").get());
        assertEquals(1, counts.get(INTERVIEW_URL + "/health").get());

        // Calling startOrJoinWakeup again while WAKING must not launch duplicate probes
        service.startOrJoinWakeup().block();
        scheduler.advanceTimeBy(Duration.ofMillis(1));
        assertEquals(1, counts.get(AUTH_URL + "/api/auth/health").get());
        assertEquals(1, counts.get(RESUME_URL + "/health").get());
        assertEquals(1, counts.get(INTERVIEW_URL + "/health").get());

        service.shutdown();
    }

    @Test
    void testIndependentReadinessAndStopProbingWhenReady() {
        Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
        AtomicBoolean resumeUp = new AtomicBoolean(false);
        AtomicBoolean interviewUp = new AtomicBoolean(false);
        VirtualTimeScheduler scheduler = VirtualTimeScheduler.create();
        MutableClock clock = new MutableClock();

        ServiceHealthService service = new ServiceHealthService(
                url -> Mono.defer(() -> {
                    counts.computeIfAbsent(url, k -> new AtomicInteger()).incrementAndGet();
                    if (url.contains("auth")) return Mono.just(true);
                    if (url.contains("resume")) {
                        return resumeUp.get() ? Mono.just(true) : Mono.error(new RuntimeException("503"));
                    }
                    if (url.contains("interview")) {
                        return interviewUp.get() ? Mono.just(true) : Mono.error(new RuntimeException("503"));
                    }
                    return Mono.just(false);
                }),
                scheduler,
                clock,
                AUTH_URL,
                RESUME_URL,
                INTERVIEW_URL,
                15000,
                540,
                3000,
                15000,
                0.0
        );

        service.startOrJoinWakeup().block();
        scheduler.advanceTimeBy(Duration.ofMillis(1));

        ServiceWakeupStatusResponse afterFirstProbe = service.getStatusSnapshot().block();
        assertNotNull(afterFirstProbe);
        assertEquals(ServiceWakeupState.READY, afterFirstProbe.services().get("auth").state());
        assertEquals(ServiceWakeupState.WAKING, afterFirstProbe.services().get("resume").state());
        assertEquals(ServiceWakeupState.WAKING, afterFirstProbe.services().get("interview").state());
        assertFalse(afterFirstProbe.allReady());
        assertEquals("UP", afterFirstProbe.authService());
        assertEquals("STARTING", afterFirstProbe.resumeService());
        assertEquals("STARTING", afterFirstProbe.interviewService());

        int authProbeCount = counts.get(AUTH_URL + "/api/auth/health").get();
        assertEquals(1, authProbeCount);

        // Advance past first retry delay (3s) -> Interview wakes up, Resume still down, Auth NOT probed again
        interviewUp.set(true);
        clock.advance(Duration.ofSeconds(3));
        scheduler.advanceTimeBy(Duration.ofSeconds(3));

        ServiceWakeupStatusResponse afterInterviewReady = service.getStatusSnapshot().block();
        assertNotNull(afterInterviewReady);
        assertEquals(ServiceWakeupState.READY, afterInterviewReady.services().get("auth").state());
        assertEquals(ServiceWakeupState.READY, afterInterviewReady.services().get("interview").state());
        assertEquals(ServiceWakeupState.WAKING, afterInterviewReady.services().get("resume").state());
        assertFalse(afterInterviewReady.allReady());
        assertEquals(1, counts.get(AUTH_URL + "/api/auth/health").get(), "READY auth service must stop probing");
        assertEquals(2, counts.get(INTERVIEW_URL + "/health").get());
        assertEquals(2, counts.get(RESUME_URL + "/health").get());

        // Advance past second retry delay (6s) -> Resume wakes up
        resumeUp.set(true);
        clock.advance(Duration.ofSeconds(6));
        scheduler.advanceTimeBy(Duration.ofSeconds(6));

        ServiceWakeupStatusResponse allReadySnapshot = service.getStatusSnapshot().block();
        assertNotNull(allReadySnapshot);
        assertTrue(allReadySnapshot.allReady());
        assertTrue(allReadySnapshot.ready());
        assertFalse(allReadySnapshot.monitoringActive());
        assertEquals("READY", allReadySnapshot.status());
        assertEquals(ServiceWakeupState.READY, allReadySnapshot.services().get("resume").state());

        // Further time passes -> no extra probes
        clock.advance(Duration.ofSeconds(30));
        scheduler.advanceTimeBy(Duration.ofSeconds(30));
        assertEquals(1, counts.get(AUTH_URL + "/api/auth/health").get());
        assertEquals(2, counts.get(INTERVIEW_URL + "/health").get());
        assertEquals(3, counts.get(RESUME_URL + "/health").get());
    }

    @Test
    void testRetryUntilMonitoringWindowExpiresThenManualRetryPreservesReadyServices() {
        Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
        AtomicBoolean useAsyncResumeSink = new AtomicBoolean(false);
        Sinks.One<Boolean> resumeRetrySink = Sinks.one();
        VirtualTimeScheduler scheduler = VirtualTimeScheduler.create();
        MutableClock clock = new MutableClock();

        ServiceHealthService service = new ServiceHealthService(
                url -> Mono.defer(() -> {
                    counts.computeIfAbsent(url, k -> new AtomicInteger()).incrementAndGet();
                    if (url.contains("resume")) {
                        return useAsyncResumeSink.get()
                                ? resumeRetrySink.asMono()
                                : Mono.error(new RuntimeException("Connection refused"));
                    }
                    return Mono.just(true);
                }),
                scheduler,
                clock,
                AUTH_URL,
                RESUME_URL,
                INTERVIEW_URL,
                15000,
                540,
                3000,
                15000,
                0.0
        );

        service.startOrJoinWakeup().block();
        scheduler.advanceTimeBy(Duration.ofMillis(1));

        // Simulate retries over 540 seconds
        for (int i = 0; i < 40; i++) {
            clock.advance(Duration.ofSeconds(15));
            scheduler.advanceTimeBy(Duration.ofSeconds(15));
        }

        ServiceWakeupStatusResponse expired = service.getStatusSnapshot().block();
        assertNotNull(expired);
        assertEquals(ServiceWakeupState.READY, expired.services().get("auth").state());
        assertEquals(ServiceWakeupState.READY, expired.services().get("interview").state());
        assertEquals(ServiceWakeupState.UNAVAILABLE, expired.services().get("resume").state());
        assertEquals("UNAVAILABLE", expired.resumeService());
        assertFalse(expired.allReady());
        assertFalse(expired.monitoringActive());
        assertTrue(expired.services().get("resume").attempts() >= 30);

        int authCountBeforeRetry = counts.get(AUTH_URL + "/api/auth/health").get();
        int interviewCountBeforeRetry = counts.get(INTERVIEW_URL + "/health").get();

        // Manual retry when Resume is waking up must NOT reset already-READY services
        useAsyncResumeSink.set(true);
        ServiceWakeupStatusResponse retryStart = service.startOrJoinWakeup().block();
        assertNotNull(retryStart);
        assertEquals(ServiceWakeupState.READY, retryStart.services().get("auth").state());
        assertEquals(ServiceWakeupState.READY, retryStart.services().get("interview").state());
        assertEquals(ServiceWakeupState.WAKING, retryStart.services().get("resume").state());

        scheduler.advanceTimeBy(Duration.ofMillis(1));
        resumeRetrySink.tryEmitValue(true);

        ServiceWakeupStatusResponse recovered = service.getStatusSnapshot().block();
        assertNotNull(recovered);
        assertTrue(recovered.allReady());
        assertEquals(ServiceWakeupState.READY, recovered.services().get("resume").state());
        assertEquals(authCountBeforeRetry, counts.get(AUTH_URL + "/api/auth/health").get());
        assertEquals(interviewCountBeforeRetry, counts.get(INTERVIEW_URL + "/health").get());
    }
}
