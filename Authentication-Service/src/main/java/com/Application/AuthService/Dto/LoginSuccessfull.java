package com.Application.AuthService.Dto;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@AllArgsConstructor
@NoArgsConstructor
@Data
@Builder
public class LoginSuccessfull {

    private String userId;
    private String username;
    private String email;
    private String role;
    private List<String> roles;
    private String status;
    private String message;

    public LoginSuccessfull(String username, String email, String role, String message) {
        this.username = username;
        this.email = email;
        this.role = role;
        this.message = message;
    }
}
