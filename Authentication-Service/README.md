# TalentPrep Authentication Service

**Identity and Access Management Microservice | Java 17 | Spring Boot**

The **Authentication Service** is the identity and access management component of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), an AI-powered, microservices-based career platform.

Built using Java 17 and Spring Boot, this service manages the complete authentication lifecycle, including user registration, email verification, secure credential management, OAuth2 authentication, JWT-based authorization, and session management.

It implements a stateless access-token authentication mechanism with persistent, rotating refresh tokens, Redis-backed token revocation, and role-based access control (RBAC). The service also integrates with Google and GitHub for social authentication and Brevo for transactional email delivery.

## Key Features

### 1. User Registration and Email Verification

- **User Registration:** Supports local account creation with email and password validation.
- **Secure Password Storage:** Uses BCrypt password hashing to securely store user credentials.
- **Email OTP Verification:** Generates a six-digit verification OTP and delivers it through Brevo.
- **OTP Expiration:** Stores verification OTPs in Redis with a five-minute time-to-live (TTL).
- **Account Verification:** Prevents unverified accounts from completing normal password-based login.
- **OTP Resending:** Allows users to request a new verification OTP.

### 2. JWT-Based Authentication and Session Management

Implements a JWT-based authentication mechanism using the HS256 signing algorithm.

- **Access Tokens:** Issues signed JWT access tokens with a 15-minute validity period.
- **Refresh Tokens:** Generates refresh tokens with a seven-day validity period.
- **Secure Cookie Management:** Delivers access and refresh tokens through HttpOnly cookies, reducing direct JavaScript access to authentication credentials.
- **Refresh Token Rotation:** Replaces the existing refresh token whenever a refresh operation succeeds.
- **Persistent Token Tracking:** Stores refresh-token records in the relational database to support token validation and revocation.
- **Token Revocation:** Uses Redis to blacklist access tokens until their remaining validity expires.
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

### 5. Role-Based Access Control (RBAC)

Implements role and permission-based authorization using Spring Security.

- **Role Management:** Defines `ROLE_USER` and `ROLE_ADMIN` roles.
- **Permission Mapping:** Associates individual permissions with roles.
- **Method-Level Security:** Uses Spring Security's `@EnableMethodSecurity` and `@PreAuthorize` annotations to enforce authorization rules.
- **Authority-Based Access:** Populates authenticated authorities from JWT role claims.
- **Protected Endpoints:** Provides role-specific endpoints to demonstrate and validate authorization behavior.

### 6. Transactional Email Integration

Integrates with the Brevo HTTP API to deliver application emails.

- Registration verification emails.
- Password reset OTP emails.
- Welcome emails after successful account verification.
- Thymeleaf-based HTML email templates for consistent email formatting.
- Centralized email delivery through reusable service components.

## Role in TalentPrep Architecture

The Authentication Service is one of the backend microservices in TalentPrep and is responsible for user identity, authentication, and authorization.

It runs on port `8081` and operates behind the [API Gateway](../api-gateway/README.md).

The API Gateway acts as the application's external entry point and routes authentication requests to this service. It also validates access-token cookies on protected routes across the other backend services.

**Core integrations:**

- **API Gateway:** Routes `/api/auth/**` requests and validates JWT access tokens on protected application routes.
- **Relational Database:** Stores user accounts, OAuth provider information, role assignments, and refresh-token records.
- **Redis:** Stores temporary OTPs and access-token revocation entries.
- **Brevo:** Handles transactional email delivery through its HTTP API.
- **Google and GitHub:** Provide external OAuth2 authentication.

**Token and session responsibilities:**

- The Authentication Service issues signed JWT access tokens.
- Refresh tokens are persisted and managed by the Authentication Service.
- The API Gateway independently validates access tokens before forwarding protected requests.
- Redis-backed revocation entries allow revoked access tokens to be rejected before their natural expiration.

The service is designed to remain behind the API Gateway rather than being exposed as a direct public authentication endpoint.

## Authentication and Token Lifecycle

The service follows two complementary authentication workflows.

**Local authentication:**

1. A user registers using an email address and password.
2. The service validates the registration request and stores the BCrypt-hashed password.
3. A verification OTP is generated, stored in Redis, and sent through Brevo.
4. The user verifies their email address using the OTP.
5. Once verified, the user can authenticate using their credentials.
6. The service issues an access token and a refresh token through HttpOnly cookies.
7. When the access token expires, the client can request a refresh operation.
8. The existing refresh token is revoked and replaced with a newly issued refresh token.
9. During logout, the access token is blacklisted, the refresh token is revoked, and authentication cookies are cleared.

**OAuth2 authentication:**

1. The user selects Google or GitHub authentication.
2. Spring Security initiates the OAuth2 authorization flow.
3. The selected provider authenticates the user.
4. The OAuth2 success handler resolves the user's identity and email.
5. The service creates or updates the corresponding user record.
6. Access and refresh tokens are issued through HttpOnly cookies.
7. The user is redirected to the configured frontend URL.

## REST API Reference

All authentication endpoints are exposed through the API Gateway under `/api/auth/**`.

| Method | Endpoint | Authentication | Description |
|---|---|---|---|
| GET | `/api/auth/health` | Public | Authentication service health check |
| POST | `/api/auth/register` | Public | Register a new user and send verification OTP |
| POST | `/api/auth/login` | Public | Authenticate credentials and issue tokens |
| GET | `/api/auth/login` | Public | Handle cancelled OAuth2 login redirection |
| POST | `/api/auth/logout` | Cookie-based | Revoke tokens and clear authentication cookies |
| POST | `/api/auth/refresh` | Refresh token cookie | Rotate refresh token and issue a new access token |
| POST | `/api/auth/send-verify-otp` | Public | Verify registration OTP |
| POST | `/api/auth/resend-otp` | Public | Resend registration verification OTP |
| POST | `/api/auth/forgot-password` | Public | Initiate password recovery |
| POST | `/api/auth/send-reset-otp` | Public | Validate password reset OTP |
| POST | `/api/auth/reset-password` | Public | Update the user's password |
| GET | `/api/auth/profile` | Authenticated | Retrieve authenticated user profile |
| GET | `/api/auth/whoami` | Optional | Inspect authentication principal information |
| GET | `/api/auth/oauth2/authorization/{provider}` | Public | Initiate Google or GitHub OAuth2 login |

**Admin RBAC & User Management Endpoints (`/api/auth/admin/**`, requires `ROLE_ADMIN` + Gateway admin check)**

| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/auth/admin/overview` | User counts (`total`, `active`, `blocked`, `suspended`, `deleted`), registration trends, and plan distribution |
| GET | `/api/auth/admin/users` | Paginated, searchable, filterable, and sortable user directory |
| GET | `/api/auth/admin/users/{userId}` | Individual user profile, status, role, and auth audit logs |
| PATCH | `/api/auth/admin/users/{userId}/status` | `BLOCK`, `UNBLOCK`, `SUSPEND`, `REACTIVATE`, `REVOKE_SESSIONS`, or `RESTORE` with Redis revocation sync |
| PATCH | `/api/auth/admin/users/{userId}/roles` | Grant/revoke `ROLE_ADMIN` or `ROLE_USER` with self-action and last-admin protection |
| DELETE | `/api/auth/admin/users/{userId}` | Controlled soft-delete (`status = DELETED`) preserving billing/usage foreign references |
| GET | `/api/auth/admin/audit-logs` | Immutable administrative RBAC & account status audit log |

**Internal Service Endpoints (`/api/auth/internal/**`, authenticated via `X-Internal-Service-Name` + `X-Internal-Service-Token`)**

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/auth/internal/entitlements/sync` | Idempotent subscription entitlement sync (`auth_entitlement_events`) from `Payment-Service` |
| POST | `/api/auth/internal/usage/sync` | Idempotent AI usage delta sync (`auth_usage_sync_events`) updating `tbl_users` usage counters without double-counting |
| GET | `/api/auth/internal/users` | Read-only user directory search including entitlement & synced AI usage fields |

**Role and permission endpoints**

| Method | Endpoint | Required Authority | Description |
|---|---|---|---|
| POST | `/roles` | `VIEW_ADMIN` | Admin authorization check |
| GET | `/roles/user` | `VIEW_USERS` | User authorization check |
| GET | `/roles/guests` | `VIEW_USERS` and `VIEW_ADMIN` | Combined authority check |

## Technology Stack

| Category | Technologies |
|---|---|
| Language | Java 17 |
| Backend Framework | Spring Boot 4.0.3 |
| Web Framework | Spring WebMVC |
| Security | Spring Security |
| Authentication | JWT, JJWT, OAuth2 Client |
| Authorization | Role-Based Access Control, Method Security |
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

The service uses environment-based configuration to manage database connectivity, Redis, JWT signing, email delivery, and OAuth2 credentials.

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
| `ADMIN_BOOTSTRAP_ENABLED` | Enables idempotent initial `ROLE_ADMIN` provisioning on startup (default `true`) |
| `ADMIN_BOOTSTRAP_EMAIL` | Initial administrator email (default `admin123@mail.com` in non-prod; must be explicitly set in `prod`) |
| `ADMIN_BOOTSTRAP_PASSWORD` | Initial administrator password hashed via BCrypt on first creation (must be strong & explicit in `prod`) |
| `ADMIN_BOOTSTRAP_USERNAME` | Display name for the bootstrap administrator account |
| `AUTH_INTERNAL_SERVICE_TOKEN` | Shared constant-time internal token for `Payment-Service` ↔ `Authentication-Service` calls |

**Admin Bootstrap & Security Guarantees:**
- The bootstrap initializer creates the admin account only if it does not exist, stores a BCrypt hash, and never resets passwords on restart.
- In `prod` / `production` profiles, startup rejects default/weak bootstrap passwords if no active `ROLE_ADMIN` exists.
- Administrators cannot block, suspend, soft-delete, or demote their own account or remove the last active `ROLE_ADMIN`.
- Blocking/suspending a user immediately revokes DB refresh tokens and writes `user:blocked:{userId}` / `user:revoked_after:{userId}` in Redis so active access tokens are rejected at both the API Gateway and Authentication-Service.

**Cookie configuration:**

For production HTTPS deployments:

- `AUTH_COOKIE_SECURE=true`
- `AUTH_COOKIE_SAME_SITE=None`

For local plain-HTTP development:

- `AUTH_COOKIE_SECURE=false`
- `AUTH_COOKIE_SAME_SITE=Lax`

The JWT signing secret must match the API Gateway configuration so that issued tokens can be validated consistently.

Do not commit API keys, OAuth2 client secrets, database credentials, or JWT signing secrets to version control.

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

cd TalentPrep-Microservices/Authentication-Service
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

The deployment environment must provide the required database, Redis, JWT, email, and OAuth2 configuration.

## Security Considerations

- Passwords are stored using BCrypt hashing rather than plaintext storage.
- JWT access tokens are digitally signed using HS256.
- Refresh tokens are persisted to support revocation and rotation.
- Access tokens are revoked through Redis-backed blacklist entries.
- Authentication credentials are transported through HttpOnly cookies.
- Email verification is required for local password-based login.
- OAuth2 authentication is handled through Spring Security.
- Role and permission checks are enforced using Spring Security method-level authorization.
- The Authentication Service is intended to operate behind the API Gateway.

CSRF protection is handled at the API Gateway using its cookie-based double-submit protection mechanism. CSRF is disabled within the Authentication Service itself, so the service should not be exposed directly to untrusted public traffic.

## Related Components

TalentPrep follows a microservices-based architecture, with each backend service responsible for a distinct application domain.

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Backend microservices and shared project structure |
| [API Gateway](../api-gateway/README.md) | Centralized routing, JWT validation, and request security |
| [Resume-RAG-Service](../Resume-RAG-Service/README.md) | Resume processing, AI-powered career assistance, and job search |
| [Interview Service](../interview-service/README.md) | Interview preparation and interview session management |
| [Frontend](../frontend/README.md) | React-based user interface |

---

**Part of TalentPrep — An AI-Powered, Microservices-Based Career Platform.**