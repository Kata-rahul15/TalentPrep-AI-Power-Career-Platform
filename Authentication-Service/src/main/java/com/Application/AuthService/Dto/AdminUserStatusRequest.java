package com.Application.AuthService.Dto;

import jakarta.validation.constraints.NotBlank;

public record AdminUserStatusRequest(
        @NotBlank(message = "Action is required (BLOCK, UNBLOCK, SUSPEND, REACTIVATE, REVOKE_SESSIONS, RESTORE)")
        String action,
        @NotBlank(message = "Audit reason is required")
        String reason
) {
}
