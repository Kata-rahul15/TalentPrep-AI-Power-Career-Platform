package com.Application.AuthService.Dto;

import jakarta.validation.constraints.NotBlank;

public record AdminUserRoleRequest(
        @NotBlank(message = "Target role is required (ROLE_USER or ROLE_ADMIN)")
        String role,
        @NotBlank(message = "Audit reason is required")
        String reason
) {
}
