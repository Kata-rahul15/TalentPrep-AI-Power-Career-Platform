package com.talentprep.payment.security;

import com.talentprep.payment.exception.PaymentException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class GatewayIdentityHelper {

    public AuthenticatedUser requireUser(HttpServletRequest request) {
        Object attr = request.getAttribute(GatewayIdentityFilter.AUTHENTICATED_USER_ATTR);
        if (attr instanceof AuthenticatedUser user) {
            return user;
        }
        throw new PaymentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED",
                "Authenticated user context is missing.");
    }

    public AuthenticatedUser requireAdmin(HttpServletRequest request) {
        AuthenticatedUser user = requireUser(request);
        if (!user.isAdmin()) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "ADMIN_ACCESS_REQUIRED",
                    "Administrator role is required.");
        }
        return user;
    }
}
