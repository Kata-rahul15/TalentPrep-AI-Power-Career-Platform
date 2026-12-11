package com.talentprep.interview.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Enforces internal service-to-service authentication for /internal/admin/** endpoints.
 * Never trusts caller-supplied X-Authenticated-User-Role headers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 4)
public class InternalAdminAuthenticationFilter extends OncePerRequestFilter {

    public static final String SERVICE_NAME_HEADER = "X-Internal-Service-Name";
    public static final String SERVICE_TOKEN_HEADER = "X-Internal-Service-Token";
    private static final String PAYMENT_SERVICE = "payment-service";

    private final String expectedToken;

    public InternalAdminAuthenticationFilter(
            @Value("${talentprep.billing.internal-token:}") String expectedToken) {
        this.expectedToken = expectedToken == null ? "" : expectedToken.trim();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/admin/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String callingService = request.getHeader(SERVICE_NAME_HEADER);
        String suppliedToken = request.getHeader(SERVICE_TOKEN_HEADER);

        if (callingService == null
                || !PAYMENT_SERVICE.equalsIgnoreCase(callingService.trim())
                || expectedToken.isBlank()
                || !constantTimeEquals(expectedToken, suppliedToken)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"status\":401,\"error\":\"INVALID_INTERNAL_SERVICE_CREDENTIAL\","
                    + "\"message\":\"The internal service credential is missing or invalid.\"}");
            return;
        }

        chain.doFilter(request, response);
    }

    private boolean constantTimeEquals(String expected, String actual) {
        if (actual == null || actual.isBlank()) return false;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.trim().getBytes(StandardCharsets.UTF_8));
    }
}
