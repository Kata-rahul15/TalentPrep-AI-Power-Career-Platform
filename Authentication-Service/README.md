# Authentication-Service

**Identity & Access Management Microservice | Java 17 | Spring Boot 4.0.3**

[![Java](https://img.shields.io/badge/Java-17-007396?style=flat-square)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.3-6DB33F?style=flat-square)](https://spring.io/projects/spring-boot)
[![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F?style=flat-square)](https://spring.io/projects/spring-security)
[![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white)](https://redis.io/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white)](https://www.postgresql.org/)

## 1. Overview

The **Authentication-Service** is the identity and access management component of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), a microservices-based career preparation platform.

Built with Java 17 and Spring Boot, it manages user identity, authentication, authorization, account lifecycle, and administrative access control.

The service provides local authentication, email verification, password recovery, Google and GitHub OAuth2 login, JWT-based authentication, and session management.

It uses Redis for OTP storage and real-time token revocation, relational database persistence for users and refresh tokens, and Role-Based Access Control (RBAC) for securing user and administrative operations.

It also integrates with Payment-Service to synchronize subscription entitlements and AI usage information.

### Responsibilities

- User registration, email verification, and credential management.
- JWT authentication and refresh-token lifecycle management.
- OAuth2 authentication through Google and GitHub.
- Password recovery and transactional email delivery.
- Role-based authorization and administrative user management.
- Account restriction, session revocation, and audit logging.
- Subscription entitlement and AI usage synchronization.

---

## 2. Key Features

### Authentication & Account Management

- Email and password registration with six-digit OTP verification.
- BCrypt password hashing.
- OTP expiration and storage using Redis.
- Password recovery through email verification.
- Google and GitHub OAuth2 authentication.
- Automatic account creation and profile updates for OAuth2 users.

### JWT & Session Management

- HS256-signed JWT access tokens with a 15-minute validity period.
- Persistent refresh tokens with a seven-day validity period.
- Automatic refresh-token rotation.
- Secure authentication cookies using `HttpOnly`.
- Redis-backed access-token blacklisting and account restrictions.
- Logout with refresh-token revocation and cookie clearing.

### Authorization & Security

- Role-Based Access Control with `ROLE_USER` and `ROLE_ADMIN`.
- Permission-based authorization using Spring Security.
- Gateway-level and service-level administrative authorization.
- Protected internal service endpoints.
- Session invalidation after account restriction or role changes.

### Administrative User Management

- Searchable, filterable, and paginated user directory.
- User profile and administrative audit inspection.
- Account blocking, suspension, restoration, and reactivation.
- Role promotion and demotion.
- Soft deletion with billing-history preservation.
- Self-action and last-administrator protection.
- Registration trends and subscription-plan distribution.

### Payment-Service Integration

- Subscription entitlement synchronization.
- AI request, token, and cost synchronization.
- Resume and interview usage tracking.
- Idempotent internal synchronization events.
- Administrative user directory and statistics endpoints.

---

## 3. System Architecture

Authentication-Service operates behind the TalentPrep API Gateway, which acts as the public entry point for frontend requests.

The service owns user identity, authentication, authorization, and user-related subscription and usage projections.

### Architecture Diagram

```mermaid
flowchart TB
    Client["React Frontend"]

    Gateway["API Gateway :8080<br/>JWT Validation · Redis Revocation<br/>Routing · Admin Authorization"]

    Auth["Authentication-Service :8081<br/>Spring Boot · Spring Security<br/>Authentication · OAuth2 · RBAC"]

    Database[("Relational Database<br/>Users · Refresh Tokens<br/>Audit & Sync Events")]

    Redis[("Redis<br/>OTP · Blacklist<br/>Account Restrictions")]

    Payment["Payment-Service :8084<br/>Subscriptions · Usage Accounting"]

    Email["Brevo Email API"]

    OAuth["Google & GitHub OAuth2"]

    Client --> Gateway
    Gateway --> Auth

    Payment -->|"Entitlement & Usage Sync"| Auth

    Auth --> Database
    Auth --> Redis
    Auth --> Email
    Auth --> OAuth
```

### Component Responsibilities

| Component | Responsibility |
|---|---|
| API Gateway | Routes authentication requests, validates JWTs, checks Redis revocation, and enforces the administrative perimeter. |
| Authentication-Service | Handles registration, login, OAuth2, token management, RBAC, and account administration. |
| Relational Database | Stores users, refresh tokens, administrative audit logs, and synchronization records. |
| Redis | Stores verification OTPs, access-token blacklist entries, account restrictions, and registration settings. |
| Payment-Service | Synchronizes subscription entitlements and AI usage information. |
| Brevo | Delivers registration verification, password recovery, and welcome emails. |
| Google & GitHub | Provide external OAuth2 authentication. |

### Inter-Service Communication

**API Gateway → Authentication-Service**

- Routes `/api/auth/**` requests.
- Enforces administrative access before forwarding protected requests.
- Blocks external access to `/api/auth/internal/**`.
- Removes untrusted identity and internal-service headers.

**Payment-Service → Authentication-Service**

- Synchronizes subscription entitlements.
- Reports AI usage and associated costs.
- Retrieves user directory information.
- Retrieves registration and subscription statistics.
- Updates the registration availability setting.

Internal requests use service authentication through `AUTH_INTERNAL_SERVICE_TOKEN` and the `X-Internal-Service-Name` header.

---

## 4. Authentication & Authorization

### 4.1 Local Authentication Flow

```mermaid
sequenceDiagram
    participant User
    participant Auth as Authentication-Service
    participant Redis
    participant DB as Database
    participant Brevo

    User->>Auth: Register with email and password
    Auth->>DB: Save BCrypt-hashed credentials
    Auth->>Redis: Store verification OTP
    Auth->>Brevo: Send verification email
    Brevo-->>User: Verification OTP

    User->>Auth: Submit OTP
    Auth->>Redis: Validate OTP
    Auth->>DB: Activate verified account

    User->>Auth: Login with credentials
    Auth->>DB: Validate credentials
    Auth-->>User: Access & Refresh HttpOnly Cookies
```

### 4.2 OAuth2 Authentication

Google and GitHub authentication are implemented using Spring Security OAuth2 Client.

The authentication process:

1. The user initiates authentication through the selected provider.
2. The provider authenticates the user.
3. The OAuth2 success handler resolves the user's identity and email.
4. The service creates or updates the corresponding account.
5. Restricted accounts are prevented from authenticating.
6. The service issues the same access and refresh-token cookies used by local authentication.
7. The user is redirected to the configured frontend URL.

GitHub integration also resolves primary verified email addresses when the public profile email is unavailable.

### 4.3 JWT Token Lifecycle

| Token | Validity | Purpose |
|---|---:|---|
| Access Token | 15 minutes | Authenticates protected requests |
| Refresh Token | 7 days | Obtains new access tokens |

Access tokens use HS256 signing and contain the user's identity, UUID, and role information.

Refresh tokens are persisted in the relational database and rotated after successful refresh operations.

Both tokens are transported using `HttpOnly` cookies.

### 4.4 Redis-Based Session Revocation

Redis provides immediate enforcement of account restrictions and token revocation.

| Redis Key | Purpose |
|---|---|
| `blacklist:{token}` | Blacklists individual access tokens until expiry |
| `user:blocked:{userId}` | Restricts access for blocked accounts |
| `user:revoked_after:{userId}` | Invalidates sessions issued before a specified timestamp |
| Registration setting key | Controls whether new registrations are enabled |

On logout, the refresh token is revoked, the current access token is blacklisted, and authentication cookies are cleared.

---

## 5. Role-Based Access Control & Administration

The service implements two primary roles:

| Role | Access |
|---|---|
| `ROLE_USER` | Standard authenticated application functionality |
| `ROLE_ADMIN` | Administrative user management and platform operations |

Administrative endpoints are protected at two levels:

1. **API Gateway:** Validates JWT authentication, checks Redis restrictions, and enforces the administrator role before forwarding protected requests.
2. **Authentication-Service:** Applies Spring Security role restrictions and method-level authorization through `@PreAuthorize`.

The administrative service also verifies that the acting administrator exists, has an active account, and holds the required role.

### Administrative Capabilities

- User directory search, filtering, sorting, and pagination.
- User profile and audit-history inspection.
- Account blocking and suspension.
- Account reactivation and restoration.
- Active session revocation.
- Administrator promotion and demotion.
- Controlled soft deletion.
- User statistics and subscription distribution.
- Administrative action auditing.

### Administrative Safety Controls

- Administrators cannot block, suspend, delete, or demote their own account.
- The last active administrator cannot be demoted or restricted.
- Role and account-status changes revoke existing sessions.
- Administrative operations require audit reasons where applicable.
- Rejected administrative actions are also recorded in audit logs.

---

## 6. Admin Account Provisioning

Initial administrator provisioning is handled by `AdminBootstrapInitializer`.

It supports environment-based configuration and idempotent account creation during application startup.

### Configuration

| Variable | Description |
|---|---|
| `ADMIN_BOOTSTRAP_ENABLED` | Enables initial administrator provisioning. |
| `ADMIN_BOOTSTRAP_EMAIL` | Initial administrator email. |
| `ADMIN_BOOTSTRAP_PASSWORD` | Initial administrator password. |
| `ADMIN_BOOTSTRAP_USERNAME` | Initial administrator display name. |

### Provisioning Behavior

- Creates an administrator if the configured email does not already exist.
- Creates a verified, active account with `ROLE_ADMIN`.
- Hashes the initial password using BCrypt.
- Does not overwrite an existing administrator's password on restart.
- Backfills legacy null account-status values to `ACTIVE`.

**Production safeguard:** Under the `prod` or `production` profile, startup fails if no active administrator exists and the required bootstrap credentials are not configured. The bootstrap password must be non-default and at least eight characters long.

Additional administrators can be promoted through the Admin Console.

Never commit administrator credentials or secrets to version control.

---

## 7. REST API Reference

All public authentication endpoints are exposed through the API Gateway under `/api/auth/**`.

### 7.1 Public & User Authentication Endpoints

| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/auth/health` | Service health check |
| POST | `/api/auth/register` | Register a new account |
| POST | `/api/auth/login` | Authenticate using credentials |
| POST | `/api/auth/logout` | Revoke tokens and clear cookies |
| POST | `/api/auth/refresh` | Rotate refresh token |
| POST | `/api/auth/send-verify-otp` | Verify registration OTP |
| POST | `/api/auth/resend-otp` | Resend verification OTP |
| POST | `/api/auth/forgot-password` | Initiate password recovery |
| POST | `/api/auth/send-reset-otp` | Validate password reset OTP |
| POST | `/api/auth/reset-password` | Update password |
| GET | `/api/auth/profile` | Retrieve authenticated profile |
| GET | `/api/auth/whoami` | Inspect authentication principal |
| GET | `/api/auth/oauth2/authorization/{provider}` | Initiate OAuth2 login |

### 7.2 Administrative Endpoints

All endpoints below require `ROLE_ADMIN`.

| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/auth/admin/overview` | User statistics, growth, and plan distribution |
| GET | `/api/auth/admin/users` | Search and paginate users |
| GET | `/api/auth/admin/users/{userId}` | Retrieve user details and audit history |
| PATCH | `/api/auth/admin/users/{userId}/status` | Update account status or revoke sessions |
| PATCH | `/api/auth/admin/users/{userId}/roles` | Update user role |
| DELETE | `/api/auth/admin/users/{userId}` | Soft-delete user account |
| GET | `/api/auth/admin/audit-logs` | Retrieve administrative audit records |

### Administrative Request Examples

**Update account status**

```json
{
  "action": "BLOCK",
  "reason": "Violation of platform policies"
}
```

Supported actions:

- `BLOCK`
- `UNBLOCK`
- `SUSPEND`
- `REACTIVATE`
- `REVOKE_SESSIONS`
- `RESTORE`

**Update user role**

```json
{
  "role": "ROLE_ADMIN",
  "reason": "Authorized administrator promotion"
}
```

Supported roles:

- `ROLE_USER`
- `ROLE_ADMIN`

### 7.3 Internal Service Endpoints

These endpoints are reserved for authenticated internal service communication and are blocked at the public API Gateway.

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/auth/internal/entitlements/sync` | Synchronize subscription entitlements |
| POST | `/api/auth/internal/usage/sync` | Synchronize AI and feature usage |
| GET | `/api/auth/internal/users` | Retrieve internal user directory |
| GET | `/api/auth/internal/users/{userId}` | Retrieve individual user summary |
| GET | `/api/auth/internal/stats` | Retrieve user and subscription statistics |
| PUT | `/api/auth/internal/settings/registration` | Update registration availability |

Internal authentication uses:

- `X-Internal-Service-Name: payment-service`
- `X-Internal-Service-Token: <configured-token>`

The service validates the shared token using constant-time comparison.

### 7.4 Role & Permission Demonstration Endpoints

| Method | Endpoint | Required Authority |
|---|---|---|
| POST | `/roles` | `VIEW_ADMIN` |
| GET | `/roles/user` | `VIEW_USERS` |
| GET | `/roles/guests` | `VIEW_USERS` and `VIEW_ADMIN` |

---

## 8. Technology Stack

| Category | Technologies |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 4.0.3 |
| Web | Spring WebMVC |
| Security | Spring Security |
| Authentication | JWT, JJWT 0.11.5, OAuth2 Client |
| Authorization | RBAC, `@EnableMethodSecurity`, `@PreAuthorize` |
| Password Security | BCrypt |
| Persistence | Spring Data JPA, Hibernate |
| Databases | PostgreSQL / MySQL drivers |
| Caching & Revocation | Redis, Spring Data Redis |
| Email Delivery | Brevo HTTP API |
| Email Templates | Thymeleaf |
| HTTP Communication | Spring RestClient |
| Build Tool | Maven |
| Utilities | Lombok |
| Deployment | Docker |

---

## 9. Project Structure

```text
Authentication-Service/
│
├── src/
│   ├── main/
│   │   ├── java/com/Application/AuthService/
│   │   │   ├── Controller/
│   │   │   │   ├── AuthController.java
│   │   │   │   ├── AdminAuthController.java
│   │   │   │   ├── InternalEntitlementController.java
│   │   │   │   └── RoleController.java
│   │   │   │
│   │   │   ├── Dto/
│   │   │   ├── Entity/
│   │   │   ├── Exception/
│   │   │   ├── OAuth/
│   │   │   │   └── Provider/
│   │   │   ├── Security/
│   │   │   ├── Service/
│   │   │   ├── config/
│   │   │   ├── repository/
│   │   │   └── EmailServiceApplication.java
│   │   │
│   │   └── resources/
│   │       ├── application.yml
│   │       ├── db/
│   │       │   └── migration/
│   │       └── templates/
│   │           └── email/
│   │
│   └── test/
│       └── java/com/Application/AuthService/
│
├── Dockerfile
├── pom.xml
└── README.md
```

### Important Components

| Component | Responsibility |
|---|---|
| `AuthController` | Public authentication and profile endpoints |
| `AdminAuthController` | Administrative user operations |
| `InternalEntitlementController` | Internal subscription and usage synchronization |
| `JwtUtil` | JWT generation and validation |
| `JwtFilter` | Request authentication |
| `SecurityConfig` | Security rules and authorization |
| `OAuth2SuccessHandler` | Successful OAuth2 authentication |
| `OAuth2FailureHandler` | OAuth2 failure handling |
| `RefreshTokenService` | Refresh-token lifecycle |
| `BlacklistService` | Token revocation |
| `OtpService` | OTP generation and verification |
| `AdminAuthService` | Administrative account management |
| `AdminBootstrapInitializer` | Initial administrator provisioning |

---

## 10. Configuration

The service uses environment-based configuration for database connectivity, Redis, JWT signing, email delivery, OAuth2, and internal service authentication.

### Environment Variables

| Variable | Description |
|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile |
| `db_url` | Database JDBC URL |
| `db_username` | Database username |
| `db_password` | Database password |
| `redis_host` | Redis hostname |
| `redis_port` | Redis port |
| `redis_username` | Redis username |
| `redis_password` | Redis password |
| `jwt_secret_key` | HS256 signing secret shared with API Gateway |
| `BREVO_API_KEY` | Brevo API key |
| `brevo.sender.email` | Email sender address |
| `brevo.sender.name` | Email sender display name |
| `google_client_id` | Google OAuth2 client ID |
| `google_client_secret` | Google OAuth2 client secret |
| `github_client_id` | GitHub OAuth2 client ID |
| `github_client_secret` | GitHub OAuth2 client secret |
| `baseUrl` | External OAuth2 redirect base URL |
| `Url_redirect` | Frontend URL after successful OAuth2 login |
| `Url_frontend` | Frontend URL for cancelled OAuth2 login |
| `AUTH_COOKIE_SECURE` | Controls the Secure cookie attribute |
| `AUTH_COOKIE_SAME_SITE` | Configures the SameSite cookie attribute |
| `ADMIN_BOOTSTRAP_ENABLED` | Enables administrator provisioning |
| `ADMIN_BOOTSTRAP_EMAIL` | Initial administrator email |
| `ADMIN_BOOTSTRAP_PASSWORD` | Initial administrator password |
| `ADMIN_BOOTSTRAP_USERNAME` | Initial administrator display name |
| `AUTH_INTERNAL_SERVICE_TOKEN` | Shared internal authentication token |

### Cookie Configuration

For production HTTPS deployments:

```env
AUTH_COOKIE_SECURE=true
AUTH_COOKIE_SAME_SITE=None
```

For local HTTP development:

```env
AUTH_COOKIE_SECURE=false
AUTH_COOKIE_SAME_SITE=Lax
```

**Important:** The JWT signing secret must match the API Gateway configuration. Internal service tokens must match the corresponding service configurations.

Never commit credentials, API keys, database passwords, or secret values to source control.

---

## 11. Local Development

### Prerequisites

- Java 17
- Maven or included Maven Wrapper
- PostgreSQL or MySQL
- Redis
- Brevo API credentials
- Google and GitHub OAuth2 credentials (optional, for social login)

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

On Windows PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

The service runs on port `8081` according to its application configuration.

**Note:** Ensure the required database, Redis instance, and environment variables are configured before starting the application.

---

## 12. Docker Deployment

The service includes a Dockerfile for building and running the Spring Boot application using Java 17.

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

The deployment environment must provide the required database, Redis, JWT, email, OAuth2, administrator bootstrap, and internal service configuration.

---

## 13. Security Considerations

The Authentication-Service implements multiple layers of security:

- BCrypt password hashing for credential storage.
- HS256-signed JWT access tokens.
- Persistent and rotating refresh tokens.
- Redis-backed token blacklisting and account restrictions.
- HttpOnly authentication cookies.
- Email verification for local password-based accounts.
- OAuth2 authentication through Spring Security.
- Gateway-level and service-level RBAC enforcement.
- Administrative self-action and last-admin safeguards.
- Audit logging for administrative operations.
- Constant-time verification of internal service tokens.

**Network security:** CSRF protection is handled at the API Gateway through cookie-based double-submit protection. CSRF is disabled inside Authentication-Service itself. Therefore, this service must not be directly exposed to untrusted public traffic. External clients should access it through the API Gateway.

---

## 14. Related Services

Authentication-Service is part of the TalentPrep microservices ecosystem.

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Complete backend architecture and service coordination |
| [API Gateway](../api-gateway/README.md) | Routing, JWT validation, Redis revocation, and CSRF |
| [Resume-RAG-Service](../Resume-RAG-Service/README.md) | Resume processing, AI career guidance, and job discovery |
| [Interview-Service](../interview-service/README.md) | AI interview orchestration and coding assessments |
| [Payment-Service](../Payment-Service/README.md) | Subscriptions, Razorpay billing, quotas, and AI usage accounting |
| [Frontend](../frontend/README.md) | Candidate workspace and administrative interface |

---

## Author

**Rahul**

B.Tech – Computer Science and Engineering

**Part of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices)** — An AI-powered career preparation platform built using Spring Boot and microservices architecture.
