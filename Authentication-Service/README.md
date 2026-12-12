# TalentPrep Authentication Service

**Identity, Access Management, RBAC & Admin User Control Microservice | Java 17 | Spring Boot**

The **Authentication Service** is the identity and access management component of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), an AI-powered, microservices-based career platform.

Built using Java 17 and Spring Boot, this service manages the complete authentication lifecycle, including user registration, email verification, secure credential management, OAuth2 authentication, JWT-based authorization, session management, administrative user control, and synced subscription/AI usage views.

It implements stateless access-token authentication with persistent, rotating refresh tokens, Redis-backed token and user-restriction revocation, role-based access control (RBAC), and idempotent internal synchronization with [Payment-Service](../Payment-Service/README.md). The service also integrates with Google and GitHub for social authentication and Brevo for transactional email delivery.

## Key Features

### 1. User Registration and Email Verification

- **User Registration:** Supports local account creation with email and password validation (respecting the admin-configurable `registrationEnabled` flag).
- **Secure Password Storage:** Uses BCrypt password hashing to securely store user credentials.
- **Email OTP Verification:** Generates a six-digit verification OTP and delivers it through Brevo.
- **OTP Expiration:** Stores verification OTPs in Redis with a five-minute time-to-live (TTL).
- **Account Verification:** Prevents unverified accounts from completing normal password-based login.
- **OTP Resending:** Allows users to request a new verification OTP.

### 2. JWT-Based Authentication and Session Management

Implements a JWT-based authentication mechanism using the HS256 signing algorithm.

- **Access Tokens:** Issues signed JWT access tokens with a 15-minute validity period containing `sub` (email), `userId` (UUID), and `role` claims.
- **Refresh Tokens:** Generates refresh tokens with a seven-day validity period.
- **Secure Cookie Management:** Delivers access and refresh tokens through `HttpOnly` cookies, reducing direct JavaScript access to authentication credentials.
- **Refresh Token Rotation:** Replaces the existing refresh token whenever a refresh operation succeeds.
- **Persistent Token Tracking:** Stores refresh-token records in the relational database to support token validation and revocation.
- **Token & Session Revocation:** Uses Redis to blacklist individual access tokens until expiry (`blacklist :{token}`) and enforce user-level restrictions (`user:blocked:{userId}`, `user:revoked_after:{userId}`).
- **Logout:** Revokes the refresh token, blacklists the current access token, and clears authentication cookies.

### 3. Password Recovery

Provides a complete OTP-based password recovery workflow.

- **Forgot Password:** Initiates password recovery for registered and verified accounts.
- **Reset OTP Generation:** Generates a six-digit password reset OTP and stores it in Redis.
- **Email Delivery:** Sends password recovery instructions through Brevo.
- **OTP Validation:** Validates the submitted OTP before allowing password changes.
- **Secure Password Updates:** Hashes the new password using BCrypt and prevents reuse of the current password.

### 4. OAuth2 Social Authentication

Supports third-party authentication through Google and GitHub using Spring Security OAuth2 Client.

- **Google Login:** Allows users to authenticate using their Google accounts.
- **GitHub Login:** Supports GitHub-based authentication.
- **Account Management:** Automatically creates or updates user records after successful OAuth2 authentication.
- **Email Resolution:** Handles GitHub accounts with private public-profile emails by retrieving the primary verified email through the GitHub API.
- **Unified Authentication:** Issues the same access-token and refresh-token cookies used by local authentication.
- **Authentication Handlers:** Uses dedicated OAuth2 success and failure handlers to manage authentication outcomes and frontend redirection.

### 5. Role-Based Access Control (RBAC) & Admin Authorization

Implements role and permission-based authorization across both the **API Gateway** and **Authentication-Service**:

- **Role Management:** Defines `ROLE_USER` and `ROLE_ADMIN` roles mapped to granular `Permissions` (`VIEW_USERS`, `VIEW_ADMIN`).
- **Gateway Perimeter Enforcement:** The [API Gateway](../api-gateway/README.md) (`JwtAuthenticationFilter`) evaluates admin paths (`/api/auth/admin/**`, `/api/admin/**`, `/api/payments/refunds`) **before** public `/api/auth/**` exemptions. Requests without a valid, non-revoked JWT carrying `ADMIN` / `ROLE_ADMIN` are rejected with `403 Forbidden` (`ADMIN_ACCESS_REQUIRED`).
- **Gateway Internal Route Isolation:** Public ingress to `/api/auth/internal/**` is blocked at the API Gateway (`403 INTERNAL_ROUTE_FORBIDDEN`), and caller-supplied identity or internal headers are stripped before forwarding.
- **Downstream Method & Filter Security:** Within `Authentication-Service`, `SecurityConfig` restricts `/api/auth/admin/**` to `.hasRole("ADMIN")`, and `AdminAuthController` enforces `@PreAuthorize("hasRole('ADMIN')")` via `@EnableMethodSecurity`. `AdminAuthService` additionally verifies the acting administrator exists in the database with `ROLE_ADMIN` and `ACTIVE` status.
- **Ordinary User Isolation:** Standard authenticated users (`ROLE_USER`) cannot access `/api/auth/admin/**` endpoints—requests are rejected with `403 Forbidden` at both the API Gateway and Authentication-Service.

### 6. Admin User Management & Billing Integrations

Provides administrative user lifecycle management, statistics, and billing/usage synchronization:

- **Admin User Management:** Paginated, searchable, filterable, and sortable user directory (`query`, `role`, `status`, `planCode`, `from`, `to`) with individual user inspection and account audit trails.
- **User Account Status Control:** Administrators can `BLOCK`, `SUSPEND`, `UNBLOCK`, `REACTIVATE`, `REVOKE_SESSIONS`, or `RESTORE` user accounts with mandatory audit reasons. Blocking or suspending immediately revokes all database refresh tokens and writes `user:blocked:{userId}` and `user:revoked_after:{userId}` in Redis.
- **Admin Role Management:** Grants or revokes `ROLE_ADMIN` / `ROLE_USER` with mandatory audit reasons, immediately revoking active sessions and refresh tokens upon privilege change.
- **Controlled Soft Deletion:** `DELETE /api/auth/admin/users/{userId}` transitions the account to `AccountStatus.DELETED` with `deletedAt` timestamp and Redis restriction, preserving foreign references in billing and usage records.
- **Safety Guards:** Prevents administrators from blocking, suspending, soft-deleting, or demoting their own account (`SELF_ACTION_FORBIDDEN`) and protects the last active `ROLE_ADMIN` (`LAST_ADMIN_PROTECTED`), recording rejected attempts in `AuthAdminAuditLog`.
- **User Statistics & Plan Distribution:** Computes total, active, blocked, suspended, deleted, and verified counts, daily/weekly/monthly registration metrics, registration trends (7–90 days), role counts, and `FREE`/`PRO`/`PRO_PLUS` plan distribution.
- **User Subscription & Usage Sync (`Payment-Service` Integration):** Stores synced entitlement fields (`plan_code`, `entitlement_version`, `entitlement_expires_at`, `resume_quota_limit`, `interview_quota_limit`) and AI usage counters (`ai_requests_used`, `ai_tokens_used`, `ai_cost_usd`, `resume_uploads_used`, `interview_sessions_used`, `usage_period_start`, `usage_period_end`) in `tbl_users` via idempotent internal endpoints (`/api/auth/internal/entitlements/sync` and `/api/auth/internal/usage/sync`).
- **Admin Audit Logging:** Persists immutable `AuthAdminAuditLog` records for every status change, role update, soft deletion, or rejected guard attempt.

### 7. Transactional Email Integration

Integrates with the Brevo HTTP API to deliver application emails.

- Registration verification emails.
- Password reset OTP emails.
- Welcome emails after successful account verification.
- Thymeleaf-based HTML email templates for consistent email formatting.

## Admin Console Preview

The Admin Platform Overview in the TalentPrep frontend surfaces Authentication-Service user telemetry (`Total Registered Users`, `Active vs Restricted`, `FREE / PRO / PRO_PLUS` breakdown, and 30-day registration trends) and links directly to the user management console:

![Admin Platform Overview and User Telemetry](../assets/screenshots/Admin-Platform-overview.png)

## Admin Account Setup

Initial administrator provisioning is handled idempotently on application startup by `AdminBootstrapInitializer` (enabled when `auth.admin-bootstrap.enabled=true`):

- **Environment-Based Configuration:** Configured via `ADMIN_BOOTSTRAP_ENABLED`, `ADMIN_BOOTSTRAP_EMAIL`, `ADMIN_BOOTSTRAP_PASSWORD`, and `ADMIN_BOOTSTRAP_USERNAME`.
- **Idempotent Creation:** On startup, `AdminBootstrapInitializer` backfills any legacy null `status` rows to `ACTIVE`. If the configured email does not yet exist, it creates a verified `LOCAL` user (`isAccountVerified=true`, `status=ACTIVE`, `role=ROLE_ADMIN`, `planCode=FREE`) with a BCrypt-hashed password.
- **Restart Safety:** If an account with the configured email already exists, startup does not overwrite its password or create duplicate records.
- **Production Hardening:** When running under `prod` or `production` Spring profiles, startup enforces that if no active `ROLE_ADMIN` exists in the database, both `ADMIN_BOOTSTRAP_EMAIL` and a strong non-default `ADMIN_BOOTSTRAP_PASSWORD` (minimum 8 characters) must be explicitly provided—otherwise startup fails with an `IllegalStateException`.

Once an initial administrator exists, additional `ROLE_ADMIN` accounts can be promoted through `PATCH /api/auth/admin/users/{userId}/roles` from the Admin Console. Never commit administrator emails, passwords, or secrets to version control.

## Role in TalentPrep Architecture

The Authentication Service runs on port `8081` behind the [API Gateway](../api-gateway/README.md) and owns user identity, authentication, RBAC, and synced user entitlement/usage projections.

```mermaid
flowchart LR
    Gateway["API Gateway (:8080)<br/>JWT Validation · Redis Revocation · Admin Perimeter"]
    Auth["Authentication-Service (:8081)<br/>Auth · OAuth2 · OTP · Admin RBAC · Internal Sync"]
    Payment["Payment-Service (:8084)<br/>Entitlement & Usage Outbox · Admin Billing"]
    AuthDB[("PostgreSQL / Relational DB<br/>tbl_users · audit logs · sync events")]
    Redis[("Redis<br/>OTPs · Blacklist · user:blocked · Registration Toggle")]
    Brevo["Brevo Email API"]
    OAuth["Google & GitHub OAuth2"]

    Gateway -->|"/api/auth/** (incl. /api/auth/admin/**)"| Auth
    Payment -->|"POST /api/auth/internal/entitlements/sync\nPOST /api/auth/internal/usage/sync\nGET /api/auth/internal/users, /stats"| Auth
    Auth --> AuthDB
    Auth --> Redis
    Auth --> Brevo
    Auth --> OAuth
```

**Core integrations:**

- **API Gateway:** Routes `/api/auth/**` requests, blocks public access to `/api/auth/internal/**`, enforces `ROLE_ADMIN` on `/api/auth/admin/**`, and checks Redis revocation/restriction keys on every protected request.
- **Payment-Service:** Pushes idempotent subscription entitlement and AI usage updates into `Authentication-Service`, queries user directory and registration statistics for the Admin Console, and syncs the public registration toggle.
- **Relational Database:** Stores `tbl_users`, refresh tokens, `auth_admin_audit_logs`, `auth_entitlement_events`, and `auth_usage_sync_events`.
- **Redis:** Stores OTPs, blacklisted access tokens (`blacklist :{token}`), blocked user flags (`user:blocked:{userId}`), session revocation timestamps (`user:revoked_after:{userId}`), and the registration toggle (`platform:setting:registration_enabled`).
- **Brevo / Google & GitHub:** Provide transactional email delivery and external OAuth2 authentication.

## Authentication and Token Lifecycle

**Local authentication:**

1. A user registers using an email address and password.
2. The service validates the registration request (and `registrationEnabled`) and stores the BCrypt-hashed password.
3. A verification OTP is generated, stored in Redis, and sent through Brevo.
4. The user verifies their email address using the OTP.
5. Once verified (and `AccountStatus.ACTIVE`), the user authenticates and receives an `AccessToken` and `RefreshToken` in `HttpOnly` cookies.
6. Refresh requests rotate the persisted refresh token and issue a fresh access token.
7. Logout revokes the refresh token, blacklists the access token in Redis, and clears cookies.

**OAuth2 authentication:**

1. The user initiates Google or GitHub login via `/api/auth/oauth2/authorization/{provider}`.
2. `OAuth2SuccessHandler` resolves the user identity/email, creates or updates the user record (blocking restricted accounts), issues `HttpOnly` auth cookies, and redirects to the frontend.

## REST API Reference

Public and user endpoints are exposed through the API Gateway under `/api/auth/**`.

### Public & User Authentication Endpoints

| Method | Endpoint | Authentication | Description |
|---|---|---|---|
| GET | `/api/auth/health` | Public | Authentication service health check |
| POST | `/api/auth/register` | Public | Register a new user and send verification OTP |
| POST | `/api/auth/login` | Public | Authenticate credentials and issue `HttpOnly` cookies |
| GET | `/api/auth/login` | Public | Handle cancelled OAuth2 login redirection |
| POST | `/api/auth/logout` | Cookie-based | Revoke refresh token, blacklist access token, and clear cookies |
| POST | `/api/auth/refresh` | Refresh token cookie | Rotate refresh token and issue a new access token |
| POST | `/api/auth/send-verify-otp` | Public | Verify registration OTP |
| POST | `/api/auth/resend-otp` | Public | Resend registration verification OTP |
| POST | `/api/auth/forgot-password` | Public | Initiate password recovery |
| POST | `/api/auth/send-reset-otp` | Public | Validate password reset OTP |
| POST | `/api/auth/reset-password` | Public | Update the user's password |
| GET | `/api/auth/profile` | Authenticated | Retrieve authenticated user profile |
| GET | `/api/auth/whoami` | Optional | Inspect authentication principal information |
| GET | `/api/auth/oauth2/authorization/{provider}` | Public | Initiate Google or GitHub OAuth2 login |

### Admin Endpoints (`/api/auth/admin/**`)

All administrative endpoints require a valid, non-revoked JWT with **`ROLE_ADMIN`** (`ADMIN` role claim). Requests from ordinary authenticated users (`ROLE_USER`) or unauthenticated callers are rejected with `403 Forbidden` at the API Gateway and again by Spring Security (`hasRole("ADMIN")` / `@PreAuthorize("hasRole('ADMIN')")`) in `Authentication-Service`.

| Method | Endpoint | Required Role | Request / Query Parameters | Description |
|---|---|---|---|---|
| GET | `/api/auth/admin/overview` | `ROLE_ADMIN` | Query: `days` (default `30`, clamped `7..90`) | Returns user totals (`totalUsers`, `activeUsers`, `blockedUsers`, `suspendedUsers`, `deletedUsers`, `verifiedUsers`), growth counts, `planDistribution`, `registrationTrend`, and `registrationEnabled`. |
| GET | `/api/auth/admin/users` | `ROLE_ADMIN` | Query: `query`, `role`, `status`, `planCode`, `from`, `to`, `sortBy`, `sortDir`, `page`, `size` | Returns paginated user directory with role, status, provider, `planCode`, `entitlementExpiresAt`, `lastLoginAt`, and timestamps. |
| GET | `/api/auth/admin/users/{userId}` | `ROLE_ADMIN` | Path: `userId` (UUID string) | Returns detailed user record and the 20 most recent `AuthAdminAuditLog` entries for the user. |
| PATCH | `/api/auth/admin/users/{userId}/status` | `ROLE_ADMIN` | Body: `{ "action": "BLOCK \| UNBLOCK \| SUSPEND \| REACTIVATE \| REVOKE_SESSIONS \| RESTORE", "reason": "..." }` | Updates account status, syncs Redis restrictions/revocations, revokes refresh tokens, logs `AuthAdminAuditLog`, and enforces self/last-admin guards. |
| PATCH | `/api/auth/admin/users/{userId}/roles` | `ROLE_ADMIN` | Body: `{ "role": "ROLE_USER \| ROLE_ADMIN", "reason": "..." }` | Grants or revokes `ROLE_ADMIN`, revokes active refresh tokens and sessions, logs audit event, and enforces self/last-admin guards. |
| DELETE | `/api/auth/admin/users/{userId}` | `ROLE_ADMIN` | Query: `reason` (optional) | Soft-deletes user (`status = DELETED`, `deletedAt` set), preserves billing/usage references, revokes sessions/tokens, and writes Redis restriction. |
| GET | `/api/auth/admin/audit-logs` | `ROLE_ADMIN` | Query: `query`, `action`, `targetUserId`, `page`, `size` | Returns paginated immutable `AuthAdminAuditLog` records. |

### Internal Service Endpoints (`/api/auth/internal/**`)

Blocked at the API Gateway (`403 Forbidden`) and authenticated by `InternalServiceAuthenticationFilter` using `X-Internal-Service-Name: payment-service` and constant-time comparison (`MessageDigest.isEqual`) against `AUTH_INTERNAL_SERVICE_TOKEN`.

| Method | Endpoint | Caller | Description |
|---|---|---|---|
| POST | `/api/auth/internal/entitlements/sync` | `payment-service` | Idempotent subscription entitlement sync (`auth_entitlement_events`) updating `plan_code`, `entitlement_version`, `entitlement_expires_at`, and quota limits in `tbl_users`. |
| POST | `/api/auth/internal/usage/sync` | `payment-service` | Idempotent AI usage delta sync (`auth_usage_sync_events`) updating `ai_requests_used`, `ai_tokens_used`, `ai_cost_usd`, and quota usage projections in `tbl_users`. |
| GET | `/api/auth/internal/users` | `payment-service` | Read-only user directory search (up to 50 matches) including entitlement and synced AI usage fields. |
| GET | `/api/auth/internal/users/{userId}` | `payment-service` | Fetch single internal user summary by UUID. |
| GET | `/api/auth/internal/stats` | `payment-service` | Returns user counts, growth metrics, `planDistribution`, and `registrationEnabled` for the Admin Billing overview. |
| PUT | `/api/auth/internal/settings/registration` | `payment-service` | Updates the Redis-backed `registrationEnabled` flag (`{ "enabled": true \| false }`). |

### Role and Permission Demonstration Endpoints

| Method | Endpoint | Required Authority | Description |
|---|---|---|---|
| POST | `/roles` | `VIEW_ADMIN` | Admin authority check |
| GET | `/roles/user` | `VIEW_USERS` | User authority check |
| GET | `/roles/guests` | `VIEW_USERS` and `VIEW_ADMIN` | Combined authority check |

## Technology Stack

| Category | Technologies |
|---|---|
| Language | Java 17 |
| Backend Framework | Spring Boot 4.0.3 |
| Web Framework | Spring WebMVC |
| Security | Spring Security |
| Authentication | JWT, JJWT (`0.11.5`), OAuth2 Client |
| Authorization | Role-Based Access Control (`ROLE_USER`, `ROLE_ADMIN`), `@EnableMethodSecurity` |
| Password Hashing | BCrypt |
| Persistence | Spring Data JPA, Hibernate |
| Databases | PostgreSQL / MySQL drivers |
| Caching and Revocation | Redis, Spring Data Redis |
| Email Delivery | Brevo HTTP API |
| Email Templates | Thymeleaf |
| HTTP Communication | Spring RestClient |
| Build Tool | Maven |
| Utilities | Lombok |
| Deployment | Docker |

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
    │   │   │   ├── AdminAuthController.java
    │   │   │   ├── AuthController.java
    │   │   │   ├── InternalEntitlementController.java
    │   │   │   └── RoleController.java
    │   │   ├── Dto/
    │   │   │   ├── AdminUserRoleRequest.java
    │   │   │   ├── AdminUserStatusRequest.java
    │   │   │   └── ...
    │   │   ├── Entity/
    │   │   │   ├── AccountStatus.java
    │   │   │   ├── AuthAdminAuditLog.java
    │   │   │   ├── AuthProvider.java
    │   │   │   ├── EntitlementSyncEvent.java
    │   │   │   ├── Permissions.java
    │   │   │   ├── RefreshToken.java
    │   │   │   ├── Role.java
    │   │   │   ├── UsageSyncEvent.java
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
    │   │   │   ├── InternalServiceAuthenticationFilter.java
    │   │   │   ├── JwtFilter.java
    │   │   │   ├── JwtUtil.java
    │   │   │   └── SecurityConfig.java
    │   │   ├── Service/
    │   │   │   ├── AdminAuthService.java
    │   │   │   ├── BlacklistService.java
    │   │   │   ├── CustomProfileService.java
    │   │   │   ├── EmailService.java
    │   │   │   ├── EmailTemplateService.java
    │   │   │   ├── OtpService.java
    │   │   │   ├── ProfileService.java
    │   │   │   ├── RedisService.java
    │   │   │   ├── RefreshTokenService.java
    │   │   │   └── UserAccessControlService.java
    │   │   ├── config/
    │   │   │   ├── AdminBootstrapInitializer.java
    │   │   │   ├── BrevoConfig.java
    │   │   │   └── RedisConfig.java
    │   │   └── repository/
    │   └── resources/
    │       ├── application.yml
    │       ├── db/migration/
    │       │   ├── V1__auth_usage_sync.sql
    │       │   └── V2__auth_quota_projection.sql
    │       └── templates/email/
    │           ├── reset-password.html
    │           ├── verify-otp.html
    │           └── welcome.html
    └── test/
        └── java/com/Application/AuthService/
            └── EmailServiceApplicationTests.java
```

## Configuration

The service uses environment-based configuration to manage database connectivity, Redis, JWT signing, email delivery, OAuth2 credentials, admin bootstrap, and internal service authentication.

| Environment Variable / Property | Description |
|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile (default: `local`) |
| `db_url` | Relational database JDBC URL |
| `db_username` | Database username |
| `db_password` | Database password |
| `redis_host` | Redis server hostname |
| `redis_port` | Redis server port |
| `redis_username` | Redis username |
| `redis_password` | Redis password |
| `jwt_secret_key` | HS256 signing secret shared with the API Gateway |
| `BREVO_API_KEY` | Brevo API key |
| `brevo.sender.email` | Configured sender email address |
| `brevo.sender.name` | Sender display name |
| `google_client_id` | Google OAuth2 client ID |
| `google_client_secret` | Google OAuth2 client secret |
| `github_client_id` | GitHub OAuth2 client ID |
| `github_client_secret` | GitHub OAuth2 client secret |
| `baseUrl` | External OAuth2 redirect base URL |
| `Url_redirect` | Frontend URL after successful OAuth2 authentication |
| `Url_frontend` | Frontend origin used for cancelled OAuth2 login redirection |
| `AUTH_COOKIE_SECURE` | Controls the Secure attribute on authentication cookies |
| `AUTH_COOKIE_SAME_SITE` | Configures the SameSite cookie attribute |
| `ADMIN_BOOTSTRAP_ENABLED` | Enables idempotent initial `ROLE_ADMIN` provisioning on startup (default: `true`) |
| `ADMIN_BOOTSTRAP_EMAIL` | Initial administrator email (must be explicitly configured in `prod`) |
| `ADMIN_BOOTSTRAP_PASSWORD` | Initial administrator password hashed via BCrypt on first creation (must be strong `>= 8` chars in `prod`) |
| `ADMIN_BOOTSTRAP_USERNAME` | Display name for the bootstrap administrator account (default: `Platform Admin`) |
| `AUTH_INTERNAL_SERVICE_TOKEN` | Shared internal token for `Payment-Service` -> `Authentication-Service` internal calls |

**Cookie configuration:**

For production HTTPS deployments:

- `AUTH_COOKIE_SECURE=true`
- `AUTH_COOKIE_SAME_SITE=None`

For local plain-HTTP development:

- `AUTH_COOKIE_SECURE=false`
- `AUTH_COOKIE_SAME_SITE=Lax`

The JWT signing secret must match the API Gateway configuration so that issued tokens can be validated consistently. Do not commit API keys, OAuth2 client secrets, admin credentials, database passwords, or JWT signing secrets to version control.

## Local Development

### Prerequisites

- Java 17
- Maven (or the included Maven Wrapper)
- PostgreSQL or MySQL
- Redis
- Brevo API credentials
- Google and GitHub OAuth2 credentials (for social login)

### Clone the Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-microservices/Authentication-Service
```

### Run Tests

```bash
./mvnw test
```

### Build the Application

```bash
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service listens on port `8081` according to its application configuration.

## Docker Deployment

The service includes a Dockerfile that builds the Spring Boot application using Maven and Java 17, then runs the packaged application in a Java 17 runtime environment.

### Build Docker Image

```bash
docker build -t talentprep-auth-service .
```

### Run Docker Container

```bash
docker run -p 8081:8081 \
  --env-file .env \
  -e SERVER_PORT=8081 \
  talentprep-auth-service
```

The deployment environment must provide the required database, Redis, JWT, email, OAuth2, bootstrap admin, and internal token configuration.

## Security Considerations

- Passwords are stored using BCrypt hashing rather than plaintext storage.
- JWT access tokens are digitally signed using HS256.
- Refresh tokens are persisted to support revocation and rotation.
- Access tokens and restricted accounts are enforced in real time via Redis (`blacklist :{token}`, `user:blocked:{userId}`, `user:revoked_after:{userId}`).
- Authentication credentials are transported through `HttpOnly` cookies.
- Email verification is required for local password-based login.
- OAuth2 authentication is handled through Spring Security.
- Administrative routes (`/api/auth/admin/**`) are protected at both the API Gateway and Authentication-Service (`ROLE_ADMIN` + `@PreAuthorize`), with self-action and last-admin protections.
- Internal routes (`/api/auth/internal/**`) are blocked at the API Gateway and require constant-time shared token verification (`InternalServiceAuthenticationFilter`).

CSRF protection is handled at the API Gateway using its cookie-based double-submit protection mechanism. CSRF is disabled within the Authentication Service itself, so the service should not be exposed directly to untrusted public traffic.

## Related Components

TalentPrep follows a microservices-based architecture, with each backend service responsible for a distinct application domain.

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Backend microservices and shared project structure |
| [API Gateway](../api-gateway/README.md) | Centralized routing, JWT/Redis validation, CSRF, and admin perimeter security |
| [Resume-RAG-Service](../Resume-RAG-Service/README.md) | Resume processing, AI-powered career assistance, and job search |
| [Interview Service](../interview-service/README.md) | Interview preparation and interview session management |
| [Payment Service](../Payment-Service/README.md) | Razorpay billing, subscriptions, quotas, AI usage accounting, and admin billing |
| [Frontend](../frontend/README.md) | React-based user and admin interface |

---

**Part of TalentPrep — An AI-Powered, Microservices-Based Career Platform.**
