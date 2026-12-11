package com.Application.AuthService.Dto;

import lombok.*;

import java.util.List;

@AllArgsConstructor
@NoArgsConstructor
@Getter
@Builder
public class LoginResponse {

    private String userId;
    private String username;
    private String email;
    private String AccessToken;
    private String RefreshToken;
    private String role;
    private List<String> roles;
    private String status;

}
