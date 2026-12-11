package com.Application.AuthService.Dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.sql.Timestamp;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProfileResponse {

    private String username;
    private String userId;
    private String email;
    private String role;
    private List<String> roles;
    private String status;
    private Boolean isAccountVerified;
    private String planCode;
    private Timestamp lastLoginAt;
    private Timestamp createdAt;
}
