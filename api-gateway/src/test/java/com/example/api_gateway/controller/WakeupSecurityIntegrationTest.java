
package com.example.api_gateway.controller;

import com.example.api_gateway.dto.ServiceStatusDto;
import com.example.api_gateway.dto.ServiceWakeupState;
import com.example.api_gateway.dto.ServiceWakeupStatusResponse;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "jwt_secret_key=talentprep_test_jwt_secret_key_min_256_bits_length",
        "JWT_SECRET_KEY=talentprep_test_jwt_secret_key_min_256_bits_length",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=6379",
        "redis_username=",
        "redis_password="
})
class WakeupSecurityIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @MockitoBean
    private ServiceHealthService serviceHealthService;

    /**
     * Creates WebTestClient using the Spring application context
     * and applies Spring Security filters.
     */
    private WebTestClient webTestClient() {

        return WebTestClient.bindToApplicationContext(applicationContext)
                .apply(SecurityMockServerConfigurers.springSecurity())
                .configureClient()
                .build();
    }

    /**
     * Creates a fake platform readiness response.
     *
     * When allReady is true, all downstream services are READY.
     * Otherwise, all downstream services are WAKING.
     */
    private ServiceWakeupStatusResponse sampleStatus(boolean allReady) {

        ServiceWakeupState downstreamState =
                allReady
                        ? ServiceWakeupState.READY
                        : ServiceWakeupState.WAKING;

        String label = allReady ? "UP" : "STARTING";

        Instant now = Instant.now();

        return new ServiceWakeupStatusResponse(
                allReady ? "READY" : "STARTING",
                allReady,
                allReady,
                !allReady,
                540,
                "UP",
                label,
                label,
                label,
                label, // PAYMENT SERVICE
                Map.of(
                        "gateway",
                        new ServiceStatusDto(
                                ServiceWakeupState.READY,
                                1,
                                now,
                                now,
                                now,
                                null
                        ),

                        "auth",
                        new ServiceStatusDto(
                                downstreamState,
                                1,
                                now,
                                now,
                                allReady ? now : null,
                                null
                        ),

                        "resume",
                        new ServiceStatusDto(
                                downstreamState,
                                1,
                                now,
                                now,
                                allReady ? now : null,
                                null
                        ),

                        "interview",
                        new ServiceStatusDto(
                                downstreamState,
                                1,
                                now,
                                now,
                                allReady ? now : null,
                                null
                        ),

                        "payment",
                        new ServiceStatusDto(
                                downstreamState,
                                1,
                                now,
                                now,
                                allReady ? now : null,
                                null
                        )
                )
        );
    }

    /**
     * Test 1:
     * Wake-up POST endpoint should work without JWT or CSRF.
     */
    @Test
    void wakeupPostSucceedsWithoutCsrfTokenOrJwt() {

        // ARRANGE: Mock the service response.
        when(serviceHealthService.startOrJoinWakeup())
                .thenReturn(Mono.just(sampleStatus(false)));

        // ACT + ASSERT: Call the actual HTTP endpoint.
        webTestClient().post()
                .uri("/api/system/wakeup")
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.allReady").isEqualTo(false)
                .jsonPath("$.services.gateway.state").isEqualTo("READY")
                .jsonPath("$.services.auth.state").isEqualTo("WAKING")
                .jsonPath("$.services.resume.state").isEqualTo("WAKING")
                .jsonPath("$.services.interview.state").isEqualTo("WAKING")
                .jsonPath("$.services.payment.state").isEqualTo("WAKING")
                .jsonPath("$.paymentService").isEqualTo("STARTING");
    }

    /**
     * Test 2:
     * Status GET and readiness endpoint should work without JWT.
     */
    @Test
    void wakeupStatusGetAndHealthReadySucceedWithoutJwt() {

        // ARRANGE
        when(serviceHealthService.getStatusSnapshot())
                .thenReturn(Mono.just(sampleStatus(true)));

        // ACT + ASSERT: Wake-up status endpoint.
        webTestClient().get()
                .uri("/api/system/wakeup/status")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.allReady").isEqualTo(true)
                .jsonPath("$.services.interview.state").isEqualTo("READY")
                .jsonPath("$.services.payment.state").isEqualTo("READY")
                .jsonPath("$.paymentService").isEqualTo("UP");

        // ACT + ASSERT: Health readiness endpoint.
        webTestClient().get()
                .uri("/health/ready")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("READY")
                .jsonPath("$.ready").isEqualTo(true)
                .jsonPath("$.authService").isEqualTo("UP")
                .jsonPath("$.resumeService").isEqualTo("UP")
                .jsonPath("$.interviewService").isEqualTo("UP")
                .jsonPath("$.paymentService").isEqualTo("UP");
    }

    /**
     * Test 3:
     * Other protected POST endpoints must still enforce CSRF.
     */
    @Test
    void otherProtectedPostEndpointsStillEnforceCsrf() {

        webTestClient().post()
                .uri("/api/auth/login")
                .exchange()
                .expectStatus().isForbidden();

        webTestClient().post()
                .uri("/api/interviews")
                .exchange()
                .expectStatus().isForbidden();

        webTestClient().post()
                .uri("/api/system/other")
                .exchange()
                .expectStatus().isForbidden();
    }
}
