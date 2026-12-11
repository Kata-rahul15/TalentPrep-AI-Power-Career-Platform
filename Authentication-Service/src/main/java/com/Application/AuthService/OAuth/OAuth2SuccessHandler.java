package com.Application.AuthService.OAuth;

import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.RefreshToken;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.Security.JwtUtil;
import com.Application.AuthService.Service.RefreshTokenService;
import com.Application.AuthService.repository.UserRepository;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.web.client.RestClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler {

    @Value("${app.url-redirect}")
    private String redirectUrl;

    @Value("${app.url-frontend:http://localhost:5173}")
    private String frontendUrl;

    @Value("${auth.cookies.secure:true}")
    private boolean cookieSecure;

    @Value("${auth.cookies.same-site:None}")
    private String cookieSameSite;

    private final UserRepository userRepository;
    private final OAuth2AuthorizedClientService authorizedClientService;
    private final JwtUtil jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final OAuth2UserInfoFactory oauth2UserInfoFactory;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication)
            throws IOException, ServletException {
        log.info("Oauth SuccessHandler Called");
        OAuth2AuthenticationToken oauthToken =
                (OAuth2AuthenticationToken) authentication;

        String registrationId =
                oauthToken.getAuthorizedClientRegistrationId();

        OAuth2User oauthUser = oauthToken.getPrincipal();

        OAuth2UserInfo userInfo =
                oauth2UserInfoFactory.getUserInfo(
                        registrationId,
                        oauthUser
                );

        String email = userInfo.getEmail();
        String name = userInfo.getName();

        if ("github".equals(registrationId) && email == null) {

            OAuth2AuthorizedClient client =
                    authorizedClientService.loadAuthorizedClient(
                            registrationId,
                            authentication.getName());

            String accessToken =
                    client.getAccessToken().getTokenValue();

            RestClient restClient = RestClient.create();

            GithubEmail[] emails = restClient.get()
                    .uri("https://api.github.com/user/emails")
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(GithubEmail[].class);

            if (emails != null) {

                for (GithubEmail githubEmail : emails) {

                    if (githubEmail.primary() && githubEmail.verified()) {

                        email = githubEmail.email();
                        break;
                    }
                }
            }
        }
        UserEntity user = userRepository.findByEmail(email).orElse(null);

        if (user == null) {

            user = UserEntity.builder()
                    .userId(UUID.randomUUID().toString())
                    .email(email)
                    .username(name)
                    .role(Role.ROLE_USER)
                    .status(AccountStatus.ACTIVE)
                    .provider(userInfo.getProvider())
                    .isAccountVerified(true)
                    .planCode("FREE")
                    .lastLoginAt(Timestamp.from(Instant.now()))
                    .build();

            userRepository.save(user);

        } else {
            if (user.effectiveStatus() != AccountStatus.ACTIVE) {
                log.warn("Blocked/suspended user attempted OAuth2 login: userId={}", user.getUserId());
                response.sendRedirect(frontendUrl + "/login?error=account_restricted");
                return;
            }

            // Update the existing user's OAuth name
            if (name != null && !name.isBlank()) {
                user.setUsername(name);
            }

            // Update the provider to the provider used for the current login
            user.setProvider(userInfo.getProvider());
            user.setLastLoginAt(Timestamp.from(Instant.now()));

            userRepository.save(user);
        }

        String accessToken = jwtUtil.generateAccessToken(
                user.getEmail(),
                user.getRole()
                        .name()
                        .replace("ROLE_", ""),
                user.getUserId()
        );

        RefreshToken refreshToken =
                refreshTokenService.createRefreshToken(user);

        ResponseCookie accessCookie =
                ResponseCookie.from("AccessToken", accessToken)
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .sameSite(cookieSameSite)
                        .path("/")
                        .maxAge(Duration.ofMinutes(15))
                        .build();

        ResponseCookie refreshCookie =
                ResponseCookie.from("RefreshToken", refreshToken.getToken())
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .sameSite(cookieSameSite)
                        .path("/api/auth")
                        .maxAge(Duration.ofDays(7))
                        .build();

        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString());


        response.sendRedirect(redirectUrl);
    }
}
