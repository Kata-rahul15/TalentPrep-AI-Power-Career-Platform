package com.Application.AuthService.Service;

import com.Application.AuthService.Dto.*;
import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.AuthProvider;
import com.Application.AuthService.Entity.RefreshToken;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import com.Application.AuthService.Exception.AccountAlreadyVerifiedException;
import com.Application.AuthService.Exception.AccountNotVerified;
import com.Application.AuthService.Exception.AccountRestrictedException;
import com.Application.AuthService.Exception.EmailAlreadyExistsException;
import com.Application.AuthService.Exception.InvalidOtpException;
import com.Application.AuthService.Security.CustomUserPrincipal;
import com.Application.AuthService.Security.JwtUtil;
import com.Application.AuthService.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.transaction.Transactional;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final EmailService emailService;
    private final RefreshTokenService refreshTokenService;
    private final OtpService otpService;
    private final BlacklistService blacklistService;
    private final UserAccessControlService userAccessControlService;

    @Value("${auth.cookies.secure:true}")
    private boolean cookieSecure;

    @Value("${auth.cookies.same-site:None}")
    private String cookieSameSite;

    public LoginResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getEmail(),
                        request.getPassword()
                )
        );

        CustomUserPrincipal principal =
                (CustomUserPrincipal) authentication.getPrincipal();

        assert principal != null;
        UserEntity user = principal.getUser();
        ensureAccountActive(user);
        if (!Boolean.TRUE.equals(user.getIsAccountVerified())) {
            throw new AccountNotVerified("Verify Your Account", request.getEmail());
        }

        user.setLastLoginAt(Timestamp.from(Instant.now()));
        userRepository.save(user);

        Role roleEnum = user.getRole() != null ? user.getRole() : Role.ROLE_USER;
        String role = roleEnum.name().replace("ROLE_", "");
        String userId = user.getUserId();
        String accessToken = jwtUtil.generateAccessToken(user.getEmail(), role, userId);
        RefreshToken refreshToken = refreshTokenService.createRefreshToken(user);

        return LoginResponse.builder()
                .userId(userId)
                .username(user.getUsername())
                .email(user.getEmail())
                .role(role)
                .roles(List.of(roleEnum.name()))
                .status(user.effectiveStatus().name())
                .AccessToken(accessToken)
                .RefreshToken(refreshToken.getToken())
                .build();
    }

    @Transactional(rollbackOn = Exception.class)
    public ProfileResponse register(ProfileRequest request) {
        if (!userAccessControlService.isRegistrationEnabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Public registration is currently disabled by an administrator.");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new EmailAlreadyExistsException("Email Already Exists");
        }

        String otp = String.valueOf(100000 + new SecureRandom().nextInt(900000));
        UserEntity newUser = UserEntity
                .builder()
                .email(request.getEmail())
                .username(request.getUsername())
                .password(passwordEncoder.encode(request.getPassword()))
                .userId(UUID.randomUUID().toString())
                .role(Role.ROLE_USER)
                .status(AccountStatus.ACTIVE)
                .provider(AuthProvider.LOCAL)
                .planCode("FREE")
                .isAccountVerified(false)
                .build();
        emailService.sendVerifyOtp(request.getEmail(),
                request.getUsername(), otp);
        userRepository.save(newUser);
        otpService.saveOtp(request.getEmail(), otp);
        return convertToResponse(newUser);
    }

    @Transactional
    public VerifyOtpResponse verifyOtp(VerifyOtpRequest request) {
        UserEntity verifyUser =userRepository.findByEmail(request.getEmail()).orElseThrow(()-> new ResponseStatusException(HttpStatus.BAD_REQUEST,"User Not Found"));
        if (verifyUser.getIsAccountVerified()) {
            throw new AccountAlreadyVerifiedException("Account Already Verified");
        }
        if (!otpService.verifyOtp(request.getEmail(), request.getOtp())) {
            throw new InvalidOtpException("Invalid Otp");
        }

        verifyUser.setIsAccountVerified(true);
        userRepository.save(verifyUser);
        otpService.deleteOtp(request.getEmail());
        emailService.sendWelcomeEmail(verifyUser.getUsername(),request.getEmail());
        return new VerifyOtpResponse(true, "Otp Successfully Verified");
    }

    private ProfileResponse convertToResponse(UserEntity newUserEntity) {
        Role roleEnum = newUserEntity.getRole() != null ? newUserEntity.getRole() : Role.ROLE_USER;
        String role = roleEnum.name().replace("ROLE_", "");
        return ProfileResponse.builder()
                .userId(newUserEntity.getUserId())
                .username(newUserEntity.getUsername())
                .email(newUserEntity.getEmail())
                .role(role)
                .roles(List.of(roleEnum.name()))
                .status(newUserEntity.effectiveStatus().name())
                .isAccountVerified(newUserEntity.getIsAccountVerified())
                .planCode(newUserEntity.getPlanCode() != null ? newUserEntity.getPlanCode() : "FREE")
                .lastLoginAt(newUserEntity.getLastLoginAt())
                .createdAt(newUserEntity.getCreatedAt())
                .build();
    }

    private void ensureAccountActive(UserEntity user) {
        AccountStatus status = user.effectiveStatus();
        if (status == AccountStatus.BLOCKED) {
            throw new AccountRestrictedException(status, "ACCOUNT_BLOCKED",
                    "Your account has been blocked by an administrator.");
        }
        if (status == AccountStatus.SUSPENDED) {
            throw new AccountRestrictedException(status, "ACCOUNT_SUSPENDED",
                    "Your account is currently suspended.");
        }
        if (status == AccountStatus.DELETED) {
            throw new AccountRestrictedException(status, "ACCOUNT_DELETED",
                    "This account has been deactivated.");
        }
    }

    public ForgotPasswordResponse forgotPassword(ForgotPasswordRequest request) {
        UserEntity user = userRepository.findByEmail(request.getEmail()).orElseThrow(
                ()-> new ResponseStatusException(HttpStatus.BAD_REQUEST,"User Not Found"));

        if (user == null) {
            throw new EmailAlreadyExistsException("Email Not Found");
        }
        if (!user.getIsAccountVerified()) {
            throw new AccountAlreadyVerifiedException("Verify your Account first");
        }

        String savedOtp = String.valueOf(100000 + new SecureRandom().nextInt(90000));

        otpService.saveOtp(request.getEmail(), savedOtp);
        emailService.sendResetOtp(request.getEmail(),user.getUsername(),savedOtp);

        return new ForgotPasswordResponse(
                true,
                "successfully sent reset otp");

    }

    public VerifyOtpResponse verifyResetOtp(VerifyOtpRequest request) {

        if (!otpService.verifyOtp(request.getEmail(), request.getOtp())) {
            throw new InvalidOtpException("Invalid Otp");
        }
        return new VerifyOtpResponse(true, "Reset Otp Verified Successfully");
    }

    public ForgotPasswordResponse resetPassword(ResetPasswordRequest request) {
        UserEntity user = userRepository.findByEmail(request.getEmail()).orElseThrow(()->
                new ResponseStatusException(HttpStatus.BAD_REQUEST,"Email Not Registered"));

        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            return new ForgotPasswordResponse(
                    false,
                    "Old Password Cannot Be your new password");
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        return new ForgotPasswordResponse(
                true,
                "Password Successfully Changed");

    }

    public ProfileResponse getProfile(Authentication authentication) {
        String email = authentication.getName();

        UserEntity user = userRepository.findByEmail(email).orElseThrow(()->
                new ResponseStatusException(HttpStatus.BAD_REQUEST,"User Not Found"));
        ensureAccountActive(user);
        return convertToResponse(user);
    }

    public void resendOtp(ResendOtpRequest request) {

        UserEntity user = userRepository.findByEmail(request.getEmail()).orElseThrow(()-> new ResponseStatusException(HttpStatus.BAD_REQUEST,"User Not Found"));

        if(Boolean.TRUE.equals(user.getIsAccountVerified())){
            throw new AccountAlreadyVerifiedException("Account Already Verified");
        }
        String otp = String.valueOf(100000 + new SecureRandom().nextInt(900000));
        emailService.sendVerifyOtp(request.getEmail(),user.getUsername(),otp);
        otpService.saveOtp(request.getEmail(),otp);
    }
    public ResponseEntity<?> refresh(String refreshToken) {

        RefreshToken token =
                refreshTokenService.rotateRefreshToken(refreshToken);

        UserEntity user = token.getUser();
        ensureAccountActive(user);

        String role = user.getRole()
                .name()
                .replace("ROLE_", "");

        String accessToken =
                jwtUtil.generateAccessToken(
                        user.getEmail(),
                        role,
                        user.getUserId()
                );

        ResponseCookie accessCookie =
                ResponseCookie.from("AccessToken", accessToken)
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .sameSite(cookieSameSite)
                        .path("/")
                        .maxAge(Duration.ofMinutes(15))
                        .build();

        ResponseCookie refreshCookie =
                ResponseCookie.from(
                                "RefreshToken",
                                token.getToken()
                        )
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .sameSite(cookieSameSite)
                        .path("/api/auth")
                        .maxAge(Duration.ofDays(7))
                        .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, accessCookie.toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .build();
    }
    public void logout(
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String refreshToken = null;
        String accessToken = jwtUtil.extractToken(request);

        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if ("RefreshToken".equals(cookie.getName())) {
                    refreshToken = cookie.getValue();
                    break;
                }
            }
        }

        RuntimeException revocationFailure = null;
        if (accessToken != null && !accessToken.isBlank()) {
            try {
                Duration remaining = jwtUtil.getRemainingValidity(accessToken);
                if (!remaining.isZero() && !remaining.isNegative()) {
                    blacklistService.blacklistToken(accessToken, remaining);
                }
            } catch (JwtException | IllegalArgumentException invalidOrExpiredAccessToken) {
                // An absent/invalid/expired access cookie needs no blacklist entry.
            } catch (RuntimeException redisFailure) {
                revocationFailure = redisFailure;
            }
        }

        if (refreshToken != null && !refreshToken.isBlank()) {
            try {
                refreshTokenService.revokeRefreshToken(refreshToken);
            } catch (RuntimeException refreshRevocationFailure) {
                if (revocationFailure == null) revocationFailure = refreshRevocationFailure;
                else revocationFailure.addSuppressed(refreshRevocationFailure);
            }
        }

        clearCookies(response);
        if (revocationFailure != null) throw revocationFailure;
    }

    private void clearCookies(HttpServletResponse response) {

            ResponseCookie accessCookie =
                    ResponseCookie.from("AccessToken","")
                            .httpOnly(true)
                            .secure(cookieSecure)
                            .sameSite(cookieSameSite)
                            .path("/")
                            .maxAge(0)
                            .build();
        ResponseCookie refreshCookie = ResponseCookie.from("RefreshToken", "")
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .sameSite(cookieSameSite)
                        .path("/api/auth")
                        .maxAge(0)
                        .build();
            response.addHeader(HttpHeaders.SET_COOKIE,accessCookie.toString());
            response.addHeader(HttpHeaders.SET_COOKIE,refreshCookie.toString());
    }

}
