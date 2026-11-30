package com.example.api_gateway.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import com.example.api_gateway.dto.ServiceStatusDto;
import com.example.api_gateway.dto.ServiceWakeupState;
import com.example.api_gateway.dto.ServiceWakeupStatusResponse;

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

    private WebTestClient webTestClient() {
        return WebTestClient.bindToApplicationContext(applicationContext)
                .apply(SecurityMockServerConfigurers.springSecurity())
                .configureClient()
                .build();
    }

    private ServiceWakeupStatusResponse sampleStatus(boolean allReady) {
        ServiceWakeupState downstreamState = allReady ? ServiceWakeupState.READY : ServiceWakeupState.WAKING;
        String label = allReady ? "UP" : "STARTING";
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
                Map.of(
                        "gateway", new ServiceStatusDto(ServiceWakeupState.READY, 1, Instant.now(), Instant.now(), Instant.now(), null),
                        "auth", new ServiceStatusDto(downstreamState, 1, Instant.now(), Instant.now(), allReady ? Instant.now() : null, null),
                        "resume", new ServiceStatusDto(downstreamState, 1, Instant.now(), Instant.now(), allReady ? Instant.now() : null, null),
                        "interview", new ServiceStatusDto(downstreamState, 1, Instant.now(), Instant.now(), allReady ? Instant.now() : null, null)
                )
        );
    }

    @Test
    void wakeupPostSucceedsWithoutCsrfTokenOrJwt() {
        when(serviceHealthService.startOrJoinWakeup()).thenReturn(Mono.just(sampleStatus(false)));

        webTestClient().post()
                .uri("/api/system/wakeup")
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.allReady").isEqualTo(false)
                .jsonPath("$.services.gateway.state").isEqualTo("READY")
                .jsonPath("$.services.interview.state").isEqualTo("WAKING");
    }

    @Test
    void wakeupStatusGetAndHealthReadySucceedWithoutJwt() {
        when(serviceHealthService.getStatusSnapshot()).thenReturn(Mono.just(sampleStatus(true)));

        webTestClient().get()
                .uri("/api/system/wakeup/status")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.allReady").isEqualTo(true)
                .jsonPath("$.services.interview.state").isEqualTo("READY");

        webTestClient().get()
                .uri("/health/ready")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("READY")
                .jsonPath("$.ready").isEqualTo(true)
                .jsonPath("$.authService").isEqualTo("UP")
                .jsonPath("$.resumeService").isEqualTo("UP")
                .jsonPath("$.interviewService").isEqualTo("UP");
    }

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
