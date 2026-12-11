package com.talentprep.payment.security;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, String email, String role) {
    public boolean isAdmin() {
        if (role == null) return false;
        String upper = role.trim().toUpperCase();
        return "ADMIN".equals(upper) || "ROLE_ADMIN".equals(upper);
    }
}
