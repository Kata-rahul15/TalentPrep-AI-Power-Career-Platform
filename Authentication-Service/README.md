# TalentPrep Authentication Service

Identity and access management microservice for TalentPrep, built with Java 17, Spring Boot, Spring Security, Spring Data JPA, Redis, OAuth2 Client, JJWT, Thymeleaf, and Brevo.

This service owns user registration, email OTP verification, BCrypt password hashing, password recovery, Google and GitHub OAuth2 login, HS256 JWT access token issuance, rotating refresh tokens persisted in the database, Redis-backed token revocation on logout, and role/permission modeling.

## Role in TalentPrep Architecture

`Authentication-Service` runs on port `8081` behind the [API Gateway](../api-gateway/README.md), which routes `/api/auth/**` requests to it and independently validates issued `AccessToken` cookies on protected routes across `Resume-RAG-Service` and `interview-service`.

- **PostgreSQL / MySQL (`tbl_users`, `refresh_tokens`):** Persistent user accounts, OAuth provider metadata, roles, and revocable refresh tokens.
- **Redis (`otp:{email}`, `blacklist :{token}`):** 5-minute TTL storage for email verification and password reset OTPs, plus remaining-TTL access token revocation entries checked by both `Authentication-Service` and `API Gateway`.
- **Brevo HTTP API (`https://api.brevo.com/v3/smtp/email`):** Sends Thymeleaf-rendered HTML emails (`welcome.html`, `verify-otp.html`, `reset-password.html`).
- **Google & GitHub OAuth2:** Social sign-in with automatic account creation/linking and GitHub primary verified email resolution via `https://api.github.com/user/emails`.

## Implemented Features

### Authentication and Token Lifecycle

- **Registration (`POST /api/auth/register`):** Validates unique email, generates a UUID `userId`, hashes the password with `BCryptPasswordEncoder`, assigns `ROLE_USER` (`AuthProvider.LOCAL`, `isAccountVerified=false`), sends a 6-digit OTP via Brevo, and stores the OTP in Redis with a 5-minute TTL.
- **Login (`POST /api/auth/login`):** Authenticates via Spring Security `AuthenticationManager` + `CustomProfileService`, blocks unverified accounts (`403` with `errorCode: "ACCOUNT_NOT_VERIFIED"`), generates a 15-minute HS256 JWT `AccessToken` (claims: `sub` = email, `role`, `userId`) and a 7-day `RefreshToken`, and sets both as `HttpOnly` cookies (`AccessToken` on `/`, `RefreshToken` on `/api/auth`).
- **Refresh Token Rotation (`POST /api/auth/refresh`):** Reads the `RefreshToken` cookie, verifies signature, expiry, and revocation status in `refresh_tokens`, marks the old token revoked, issues a new `RefreshToken` + `AccessToken`, and returns updated `HttpOnly` cookies.
- **Logout (`POST /api/auth/logout`):** Blacklists the current `AccessToken` in Redis (`blacklist :<token>`) for its remaining validity duration, revokes the `RefreshToken` in the database, and clears both cookies (`maxAge=0`).
- **Session Inspection (`GET /api/auth/profile`, `GET /api/auth/whoami`):** Returns authenticated user profile details or Spring Security principal info.

### Email Verification and Password Recovery

- **Verify Registration OTP (`POST /api/auth/send-verify-otp`):** Validates the 6-digit OTP from Redis, marks `isAccountVerified=true`, deletes the OTP, and sends a welcome email.
- **Resend Verification OTP (`POST /api/auth/resend-otp`):** Issues and emails a fresh 6-digit verification OTP for unverified accounts.
- **Forgot Password (`POST /api/auth/forgot-password`):** Requires a verified account, generates a 6-digit reset OTP, saves it in Redis (`otp:{email}`), and emails it via Brevo.
- **Verify Reset OTP (`POST /api/auth/send-reset-otp`):** Validates the password reset OTP against Redis.
- **Reset Password (`POST /api/auth/reset-password`):** Rejects reusing the current password and updates the BCrypt-hashed password in `tbl_users`.

### OAuth2 Social Login

Configured in `SecurityConfig`, `OAuth2SuccessHandler`, and `OAuth2FailureHandler`:

- Authorization endpoint base URI: `/api/auth/oauth2/authorization/{registrationId}` (`google`, `github`).
- Redirection endpoint base URI: `/api/auth/login/oauth2/code/{registrationId}`.
- For GitHub logins where the public profile email is null, `OAuth2SuccessHandler` calls `https://api.github.com/user/emails` using the OAuth2 access token to select the primary verified email.
- Automatically creates or updates the `UserEntity` (`isAccountVerified=true`, `ROLE_USER`), issues `AccessToken` and `RefreshToken` cookies, and redirects to `${app.url-redirect}` (default `http://localhost:5173/home`).
- `GET /api/auth/login` redirects cancelled OAuth flows to `${app.url-frontend}/login?oauth=cancelled`.
- `OAuth2FailureHandler` handles OAuth authentication failures.

### Role-Based Access Control (RBAC)

- `Role` enum: `ROLE_USER` (`VIEW_USERS`) and `ROLE_ADMIN` (`VIEW_ADMIN`, `VIEW_USERS`).
- `@EnableMethodSecurity` enabled in `SecurityConfig`; `JwtFilter` populates authorities (`ROLE_*` and permission names) from the JWT `role` claim.
- `RoleController` exposes `/roles`, `/roles/user`, and `/roles/guests` protected by `@PreAuthorize` authority checks.

## REST API Reference

| Method | Path | Auth Required | Purpose |
|---|---|---|---|
| `GET` | `/api/auth/health` | No | Health check (`"Authentication Service Running!"`) |
| `POST` | `/api/auth/register` | No | Register local user and send verification OTP |
| `POST` | `/api/auth/login` | No | Authenticate credentials and set `AccessToken` + `RefreshToken` cookies |
| `GET` | `/api/auth/login` | No | Redirect cancelled OAuth2 login to frontend |
| `POST` | `/api/auth/logout` | Cookie-based | Blacklist access token, revoke refresh token, clear auth cookies |
| `POST` | `/api/auth/refresh` | `RefreshToken` cookie | Rotate refresh token and reissue `AccessToken` + `RefreshToken` cookies |
| `POST` | `/api/auth/send-verify-otp` | No | Verify registration email OTP and send welcome email |
| `POST` | `/api/auth/resend-otp` | No | Resend registration verification OTP |
| `POST` | `/api/auth/forgot-password` | No | Send password reset OTP to verified email |
| `POST` | `/api/auth/send-reset-otp` | No | Verify password reset OTP |
| `POST` | `/api/auth/reset-password` | No | Update user password |
| `GET` | `/api/auth/profile` | Authenticated | Get `username` and `email` for authenticated user |
| `GET` | `/api/auth/whoami` | Optional | Return authentication class and principal name |
| `GET` | `/api/auth/oauth2/authorization/{provider}` | No | Initiate `google` or `github` OAuth2 login |
| `POST` | `/roles` | `VIEW_ADMIN` | Admin authority check endpoint |
| `GET` | `/roles/user` | `VIEW_USERS` | User authority check endpoint |
| `GET` | `/roles/guests` | `VIEW_USERS` + `VIEW_ADMIN` | Combined authority check endpoint |

> Note: CSRF is disabled on `Authentication-Service` itself because CSRF double-submit protection is enforced at the [API Gateway](../api-gateway/README.md). Keep `Authentication-Service` private behind the gateway.

## Technology Stack

- **Language & Runtime:** Java 17
- **Framework:** Spring Boot `4.0.3` (WebMVC, Security, Data JPA, Validation, OAuth2 Client, Data Redis, Mail, Thymeleaf)
- **JWT:** `io.jsonwebtoken` (`jjwt-api`, `jjwt-impl`, `jjwt-jackson` `0.11.5`), HS256
- **Databases:** PostgreSQL (`org.postgresql:postgresql`) and MySQL (`com.mysql:mysql-connector-j`) drivers included; Hibernate `ddl-auto: update`
- **Cache / Token Store:** Redis
- **Email Delivery:** Brevo HTTP v3 API via Spring `RestClient` + Thymeleaf HTML templates
- **Utilities:** Lombok
- **Build:** Maven Wrapper (`./mvnw`)

## Project Structure

```text
Authentication-Service/
├── Dockerfile
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/Application/AuthService/
    │   │   ├── EmailServiceApplication.java
    │   │   ├── Controller/
    │   │   │   ├── AuthController.java
    │   │   │   └── RoleController.java
    │   │   ├── Dto/
    │   │   ├── Entity/
    │   │   │   ├── AuthProvider.java
    │   │   │   ├── Permissions.java
    │   │   │   ├── RefreshToken.java
    │   │   │   ├── Role.java
    │   │   │   └── UserEntity.java
    │   │   ├── Exception/
    │   │   ├── OAuth/
    │   │   │   ├── OAuth2FailureHandler.java
    │   │   │   ├── OAuth2SuccessHandler.java
    │   │   │   ├── OAuth2UserInfo.java
    │   │   │   ├── OAuth2UserInfoFactory.java
    │   │   │   └── Provider/
    │   │   ├── Security/
    │   │   │   ├── CustomUserPrincipal.java
    │   │   │   ├── JwtFilter.java
    │   │   │   ├── JwtUtil.java
    │   │   │   └── SecurityConfig.java
    │   │   ├── Service/
    │   │   │   ├── BlacklistService.java
    │   │   │   ├── CustomProfileService.java
    │   │   │   ├── EmailService.java
    │   │   │   ├── EmailTemplateService.java
    │   │   │   ├── OtpService.java
    │   │   │   ├── ProfileService.java
    │   │   │   ├── RedisService.java
    │   │   │   └── RefreshTokenService.java
    │   │   ├── config/
    │   │   │   ├── BrevoConfig.java
    │   │   │   └── RedisConfig.java
    │   │   └── repository/
    │   └── resources/
    │       ├── application.yml
    │       └── templates/email/
    │           ├── reset-password.html
    │           ├── verify-otp.html
    │           └── welcome.html
    └── test/
        └── java/com/Application/AuthService/
            └── EmailServiceApplicationTests.java
```

## Configuration

| Variable | Description | Default / Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | `local` |
| `db_url` | JDBC URL (PostgreSQL or MySQL) | Required |
| `db_username` | Database username | Required |
| `db_password` | Database password | Required |
| `redis_host` | Redis host | Required |
| `redis_port` | Redis port | Required |
| `redis_username` | Redis username | Required |
| `redis_password` | Redis password | Required |
| `jwt_secret_key` | HS256 signing secret (must match API Gateway) | Required |
| `BREVO_API_KEY` | Brevo v3 API key (`brevo.api-key`) | Required for sending emails |
| `brevo.sender.email` | Sender email address property | Configurable (`brevo.sender.email`) |
| `brevo.sender.name` | Sender display name property | `TalentPrep` |
| `google_client_id` | Google OAuth2 client ID | Required for Google login |
| `google_client_secret` | Google OAuth2 client secret | Required for Google login |
| `github_client_id` | GitHub OAuth2 client ID | Required for GitHub login |
| `github_client_secret` | GitHub OAuth2 client secret | Required for GitHub login |
| `baseUrl` | External OAuth2 redirect base URL | `http://localhost:8080/api/auth` (Google default) |
| `Url_redirect` | Post-OAuth2 success redirect URL | `http://localhost:5173/home` |
| `Url_frontend` | Frontend origin for cancelled OAuth redirect | `http://localhost:5173` |
| `AUTH_COOKIE_SECURE` | `Secure` attribute on auth cookies | `true` |
| `AUTH_COOKIE_SAME_SITE` | `SameSite` attribute on auth cookies | `None` |

For local plain-HTTP development, set `AUTH_COOKIE_SECURE=false` and `AUTH_COOKIE_SAME_SITE=Lax`.

## Local Development and Build

### Prerequisites

- Java 17
- PostgreSQL or MySQL database
- Redis instance
- Brevo API key (and Google/GitHub OAuth2 credentials if testing social login)

### Run Tests and Build

```bash
./mvnw test
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service listens on port `8081` as configured in `application.yml`.

### Docker Deployment

`Dockerfile` uses `maven:3.9.11-eclipse-temurin-17` to build `target/Auth-service.jar` and runs it with `eclipse-temurin:17-jdk` (`EXPOSE 8080`, override `SERVER_PORT` or `server.port` as needed for your deployment platform).

```bash
docker build -t talentprep-auth-service .
docker run -p 8081:8081 --env-file .env -e SERVER_PORT=8081 talentprep-auth-service
```

## Related Repositories

- Backend Monorepo: [Kata-rahul15/TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- Frontend Client: [Kata-rahul15/TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)
- Sibling Services: [API Gateway](../api-gateway/README.md), [Resume-RAG-Service](../Resume-RAG-Service/README.md), [interview-service](../interview-service/README.md), [frontend](../frontend/README.md)
