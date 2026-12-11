package com.talentprep.payment.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class GatewayIdentityFilter extends OncePerRequestFilter {

    public static final String AUTH_USER_ID_HEADER = "X-Authenticated-User-Id";
    public static final String FALLBACK_USER_ID_HEADER = "X-User-Id";
    public static final String AUTH_USER_EMAIL_HEADER = "X-Authenticated-User-Email";
    public static final String FALLBACK_USER_EMAIL_HEADER = "X-User-Email";
    public static final String AUTH_USER_ROLE_HEADER = "X-Authenticated-User-Role";
    public static final String AUTHENTICATED_USER_ATTR = GatewayIdentityFilter.class.getName() + ".AUTHENTICATED_USER";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/health")
                || path.equals("/health/ready")
                || path.startsWith("/actuator/")
                || path.equals("/actuator")
                || path.startsWith("/internal/")
                || path.startsWith("/api/payments/webhooks/")
                || path.equals("/api/payments/plans")
                || path.equals("/api/payments/config")
                || path.equals("/api/billing/plans")
                || path.equals("/api/billing/config");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String rawUserId = firstNonBlank(
                request.getHeader(AUTH_USER_ID_HEADER),
                request.getHeader(FALLBACK_USER_ID_HEADER));

        if (rawUserId == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "MISSING_GATEWAY_IDENTITY",
                    "A trusted user identity from the API Gateway is required.");
            return;
        }

        UUID userId;
        try {
            userId = UUID.fromString(rawUserId.trim());
        } catch (IllegalArgumentException ex) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "INVALID_GATEWAY_IDENTITY",
                    "Authenticated user ID header is not a valid UUID.");
            return;
        }

        String email = firstNonBlank(
                request.getHeader(AUTH_USER_EMAIL_HEADER),
                request.getHeader(FALLBACK_USER_EMAIL_HEADER));
        String role = request.getHeader(AUTH_USER_ROLE_HEADER);

        AuthenticatedUser user = new AuthenticatedUser(userId, email, role);
        String path = request.getRequestURI();
        if ((path.startsWith("/api/admin/") || path.equals("/api/payments/refunds")) && !user.isAdmin()) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "ADMIN_ACCESS_REQUIRED",
                    "Administrator privileges are required for this endpoint.");
            return;
        }

        request.setAttribute(AUTHENTICATED_USER_ATTR, user);
        chain.doFilter(request, response);
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) return primary.trim();
        if (fallback != null && !fallback.isBlank()) return fallback.trim();
        return null;
    }

    private void writeError(HttpServletResponse response, int status, String code, String msg) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(String.format(
                "{\"status\":%d,\"errorCode\":\"%s\",\"message\":\"%s\"}", status, code, msg));
    }
}
