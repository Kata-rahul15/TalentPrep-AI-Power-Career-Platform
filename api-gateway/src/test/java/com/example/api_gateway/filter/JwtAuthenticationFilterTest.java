package com.example.api_gateway.filter;

import com.example.api_gateway.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private JwtUtil jwtUtil;
    private JwtAuthenticationFilter filter;
    private GatewayFilterChain filterChain;

    @BeforeEach
    void setUp() {
        jwtUtil = Mockito.mock(JwtUtil.class);
        filter = new JwtAuthenticationFilter(jwtUtil);
        filterChain = Mockito.mock(GatewayFilterChain.class);
        when(filterChain.filter(any(ServerWebExchange.class))).thenReturn(Mono.empty());
    }

    @Test
    void testPublicRoutePassesThroughAndStripsIdentityHeaders() {
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/auth/login")
                .header("X-Authenticated-User-Id", "attacker-id")
                .header("X-Authenticated-User-Email", "attacker@example.com")
                .header("X-User-Email", "attacker@example.com")
                .header("X-User-Id", "attacker-id")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(filter.filter(exchange, filterChain))
                .verifyComplete();

        verify(filterChain).filter(Mockito.argThat(ex -> {
            assertNull(ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Id"));
            assertNull(ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Email"));
            assertNull(ex.getRequest().getHeaders().getFirst("X-User-Id"));
            assertNull(ex.getRequest().getHeaders().getFirst("X-User-Email"));
            return true;
        }));
    }

    @Test
    void testProtectedRouteWithoutCookieReturns401() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me").build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(filter.filter(exchange, filterChain))
                .verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void testProtectedRouteWithInvalidCookieReturns401() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me")
                .cookie(new HttpCookie("AccessToken", "invalid.jwt.token"))
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        when(jwtUtil.validateToken("invalid.jwt.token"))
                .thenReturn(Mono.error(new RuntimeException("Invalid token")));

        StepVerifier.create(filter.filter(exchange, filterChain))
                .verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void testProtectedRouteWithBlacklistedCookieReturns401() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me")
                .cookie(new HttpCookie("AccessToken", "blacklisted.jwt.token"))
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        when(jwtUtil.validateToken("blacklisted.jwt.token"))
                .thenReturn(Mono.error(new IllegalArgumentException("Token has been revoked")));

        StepVerifier.create(filter.filter(exchange, filterChain))
                .verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void testRevocationStoreFailureReturns503() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me")
                .cookie(new HttpCookie("AccessToken", "valid.jwt.token"))
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        when(jwtUtil.validateToken("valid.jwt.token")).thenReturn(Mono.error(
                new com.example.api_gateway.security.TokenRevocationStoreUnavailableException(
                        new IllegalStateException("Redis down"))));

        StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exchange.getResponse().getStatusCode());
    }

    @Test
    void testWakeupEndpointsBypassJwtAndStripIdentityHeaders() {
        for (String publicPath : new String[]{"/api/system/wakeup", "/api/system/wakeup/status", "/health/ready"}) {
            MockServerHttpRequest request = MockServerHttpRequest.get(publicPath)
                    .header("X-Authenticated-User-Id", "spoofed-id")
                    .build();
            MockServerWebExchange exchange = MockServerWebExchange.from(request);

            StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();
            verify(filterChain).filter(Mockito.argThat(ex ->
                    ex.getRequest().getURI().getPath().equals(publicPath) &&
                    ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Id") == null));
        }

        // Only exact wakeup endpoints are public, not all of /api/system/**
        MockServerHttpRequest otherSystemReq = MockServerHttpRequest.post("/api/system/other").build();
        MockServerWebExchange otherExchange = MockServerWebExchange.from(otherSystemReq);
        StepVerifier.create(filter.filter(otherExchange, filterChain)).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, otherExchange.getResponse().getStatusCode());
    }

    @Test
    void testOptionsPreflightDoesNotRequireJwt() {
        MockServerHttpRequest request = MockServerHttpRequest.options("/api/interviews")
                .header("X-User-Id", "spoofed")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();
        verify(filterChain).filter(Mockito.argThat(ex -> ex.getRequest().getHeaders().getFirst("X-User-Id") == null));
    }

    @Test
    void testProtectedRouteWithValidTokenMissingUserIdIsRejected() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me")
                .cookie(new HttpCookie("AccessToken", "valid-but-incomplete.jwt.token"))
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        Jwt jwt = new Jwt("valid-but-incomplete.jwt.token", Instant.now(), Instant.now().plusSeconds(900),
                Map.of("alg", "HS256"), Map.of("sub", "person@example.com"));
        when(jwtUtil.validateToken("valid-but-incomplete.jwt.token")).thenReturn(Mono.just(jwt));

        StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void testProtectedRouteWithValidCookieInjectsIdentityAndStripsSpoofedHeaders() {
        String testUserId = UUID.randomUUID().toString();
        String testEmail = "realuser@example.com";

        MockServerHttpRequest request = MockServerHttpRequest.get("/api/resumes/me")
                .cookie(new HttpCookie("AccessToken", "valid.jwt.token"))
                .header("X-Authenticated-User-Id", "attacker-id")
                .header("X-Authenticated-User-Email", "attacker@example.com")
                .header("X-User-Email", "attacker@example.com")
                .header("X-User-Id", "attacker-id")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        Jwt jwt = new Jwt(
                "valid.jwt.token",
                Instant.now(),
                Instant.now().plusSeconds(900),
                Map.of("alg", "HS256"),
                Map.of("sub", testEmail, "userId", testUserId)
        );

        when(jwtUtil.validateToken("valid.jwt.token")).thenReturn(Mono.just(jwt));

        StepVerifier.create(filter.filter(exchange, filterChain))
                .verifyComplete();

        verify(filterChain).filter(Mockito.argThat(ex -> {
            String passedAuthUserId = ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Id");
            String passedAuthEmail = ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Email");
            String passedUserId = ex.getRequest().getHeaders().getFirst("X-User-Id");
            String passedEmail = ex.getRequest().getHeaders().getFirst("X-User-Email");
            String tokenExpiry = ex.getRequest().getHeaders().getFirst("X-Authenticated-Token-Expires-At");

            return tokenExpiry != null && testUserId.equals(passedAuthUserId) &&
                   testEmail.equals(passedAuthEmail) &&
                   testUserId.equals(passedUserId) &&
                   testEmail.equals(passedEmail);
        }));
    }

    @Test
    void testStripsSpoofedRoleHeaderAndInjectsRoleFromJwt() {
        String testUserId = UUID.randomUUID().toString();
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/admin/billing/overview")
                .cookie(new HttpCookie("AccessToken", "admin.jwt.token"))
                .header("X-Authenticated-User-Role", "ADMIN")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        Jwt jwt = new Jwt(
                "admin.jwt.token",
                Instant.now(),
                Instant.now().plusSeconds(900),
                Map.of("alg", "HS256"),
                Map.of("sub", "admin@talentprep.io", "userId", testUserId, "role", "ADMIN")
        );
        when(jwtUtil.validateToken("admin.jwt.token")).thenReturn(Mono.just(jwt));

        StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();

        verify(filterChain).filter(Mockito.argThat(ex ->
                "ADMIN".equals(ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Role"))
                        && testUserId.equals(ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Id"))));
    }

    @Test
    void testRazorpayWebhookPathBypassesJwtCookieAndStripsHeaders() {
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/payments/webhooks/razorpay")
                .header("X-Authenticated-User-Role", "ADMIN")
                .header("X-Razorpay-Signature", "sig_123")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(filter.filter(exchange, filterChain)).verifyComplete();

        verify(filterChain).filter(Mockito.argThat(ex ->
                ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Role") == null
                        && "sig_123".equals(ex.getRequest().getHeaders().getFirst("X-Razorpay-Signature"))));
    }

    @Test
    void testAuthAdminRouteRequiresAdminJwtAndRejectsNormalUserOrUnauthenticated() {
        // 1. Unauthenticated /api/auth/admin/users must NOT bypass via /api/auth/** public path
        MockServerHttpRequest unauthReq = MockServerHttpRequest.get("/api/auth/admin/users").build();
        MockServerWebExchange unauthEx = MockServerWebExchange.from(unauthReq);
        StepVerifier.create(filter.filter(unauthEx, filterChain)).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, unauthEx.getResponse().getStatusCode());

        // 2. Normal USER role -> 403 Forbidden
        String userId = UUID.randomUUID().toString();
        MockServerHttpRequest userReq = MockServerHttpRequest.get("/api/auth/admin/users")
                .cookie(new HttpCookie("AccessToken", "user.jwt.token"))
                .header("X-Authenticated-User-Role", "ADMIN")
                .build();
        MockServerWebExchange userEx = MockServerWebExchange.from(userReq);
        Jwt userJwt = new Jwt("user.jwt.token", Instant.now(), Instant.now().plusSeconds(900),
                Map.of("alg", "HS256"), Map.of("sub", "user@mail.com", "userId", userId, "role", "USER"));
        when(jwtUtil.validateToken("user.jwt.token")).thenReturn(Mono.just(userJwt));

        StepVerifier.create(filter.filter(userEx, filterChain)).verifyComplete();
        assertEquals(HttpStatus.FORBIDDEN, userEx.getResponse().getStatusCode());

        // 3. Admin role -> passes with injected headers
        MockServerHttpRequest adminReq = MockServerHttpRequest.get("/api/auth/admin/users")
                .cookie(new HttpCookie("AccessToken", "admin.jwt.token"))
                .build();
        MockServerWebExchange adminEx = MockServerWebExchange.from(adminReq);
        Jwt adminJwt = new Jwt("admin.jwt.token", Instant.now(), Instant.now().plusSeconds(900),
                Map.of("alg", "HS256"), Map.of("sub", "admin@mail.com", "userId", userId, "role", "ADMIN"));
        when(jwtUtil.validateToken("admin.jwt.token")).thenReturn(Mono.just(adminJwt));

        StepVerifier.create(filter.filter(adminEx, filterChain)).verifyComplete();
        verify(filterChain).filter(Mockito.argThat(ex ->
                "/api/auth/admin/users".equals(ex.getRequest().getURI().getPath())
                        && "ADMIN".equals(ex.getRequest().getHeaders().getFirst("X-Authenticated-User-Role"))));
    }

    @Test
    void testInternalRoutesBlockedAndInternalHeadersStripped() {
        MockServerHttpRequest internalAuthReq = MockServerHttpRequest.get("/api/auth/internal/users")
                .header("X-Internal-Service-Name", "payment-service")
                .header("X-Internal-Service-Token", "secret")
                .build();
        MockServerWebExchange internalAuthEx = MockServerWebExchange.from(internalAuthReq);
        StepVerifier.create(filter.filter(internalAuthEx, filterChain)).verifyComplete();
        assertEquals(HttpStatus.FORBIDDEN, internalAuthEx.getResponse().getStatusCode());

        MockServerHttpRequest internalPaymentReq = MockServerHttpRequest.post("/internal/payments/usage").build();
        MockServerWebExchange internalPaymentEx = MockServerWebExchange.from(internalPaymentReq);
        StepVerifier.create(filter.filter(internalPaymentEx, filterChain)).verifyComplete();
        assertEquals(HttpStatus.FORBIDDEN, internalPaymentEx.getResponse().getStatusCode());
    }
}
