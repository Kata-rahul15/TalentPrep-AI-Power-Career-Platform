# TalentPrep API Gateway

Reactive API Gateway for the TalentPrep microservices platform, built with Java, Spring Boot, Spring Cloud Gateway, Spring Security, Redis, WebFlux, and WebClient.

The API Gateway serves as the **single public backend entry point** for the TalentPrep frontend. It centralizes request routing, authentication enforcement, CSRF protection, token revocation checks, trusted identity propagation, WebSocket forwarding, and backend service readiness monitoring.

## Key Features

### 1. Centralized API Routing

Routes frontend requests to the appropriate backend microservice without exposing internal service endpoints directly.

| Route | Target Service |
|---|---|
| `/api/auth/**` | Authentication-Service (`/api/auth/admin/**` enforced as `ROLE_ADMIN`; `/api/auth/internal/**` blocked externally) |
| `/api/resumes/**` | Resume-RAG-Service |
| `/api/job-descriptions/**` | Resume-RAG-Service |
| `/api/interviews/**` | Interview-Service |
| `/ws/interviews/**` | Interview-Service WebSocket |
| `/api/payments/**`, `/api/subscriptions/**`, `/api/billing/**` | Payment-Service |
| `/api/admin/billing/**` | Payment-Service (`ROLE_ADMIN` enforced at Gateway + downstream) |
| `/api/admin/services/health` | API Gateway aggregated microservice & Redis health check (`ROLE_ADMIN`) |

**Admin & Perimeter Hardening:**
- Admin routes (`/api/auth/admin/**`, `/api/admin/**`, `/api/payments/refunds`) are evaluated **before** public route exemptions and require a valid non-revoked JWT with `ADMIN` / `ROLE_ADMIN` role.
- Internal service paths (`/api/auth/internal/**`, `/internal/**`) are blocked from public Gateway ingress (`403 Forbidden`), and `X-Internal-Service-Token` / `X-Internal-Service-Name` headers are stripped on ingress.
- Redis checks both per-token blacklists (`blacklist :{token}`) and user-level restrictions (`user:blocked:{userId}`, `user:revoked_after:{userId}`).

Service destinations are configurable through environment variables, allowing the gateway to work across local and deployed environments.

### 2. JWT Authentication & Token Revocation

Implements reactive JWT authentication through a custom security filter.

- Extracts access tokens from HttpOnly cookies.
- Validates JWT signatures using HS256.
- Verifies token expiration and required claims.
- Validates the user's email and UUID identity claims.
- Checks Redis for revoked access tokens.
- Rejects revoked or invalid tokens before forwarding requests.
- Protects both HTTP requests and WebSocket connection handshakes.

**Fail-closed revocation validation:** If Redis is unavailable or token revocation cannot be verified, protected requests are rejected with `503 Service Unavailable` rather than being allowed through without a security check.

### 3. Trusted Identity Propagation

Establishes a trusted identity boundary between the client and downstream microservices.

- Removes caller-supplied authentication and identity headers.
- Validates the access token before establishing the user's identity.
- Injects trusted identity headers into downstream requests.
- Propagates user ID, email, and JWT expiration information.

Identity headers propagated internally:

- `X-Authenticated-User-Id`
- `X-User-Id`
- `X-Authenticated-User-Email`
- `X-User-Email`
- `X-Authenticated-Token-Expires-At`

This prevents frontend requests from directly supplying trusted identity values to backend services.

### 4. CSRF Protection

Implements double-submit cookie CSRF protection for state-changing requests.

- Generates and exposes the CSRF token through a dedicated endpoint.
- Stores the token in the `XSRF-TOKEN` cookie.
- Supports the `X-XSRF-TOKEN` request header.
- Validates CSRF tokens on POST, PUT, PATCH, and DELETE requests.
- Supports configurable cookie security and SameSite policies.
- Exempts safe HTTP methods and the designated service wake-up endpoint.

The frontend can retrieve the CSRF token before performing protected state-changing operations.

### 5. WebSocket Proxying

Supports real-time interview communication by forwarding WebSocket traffic through the same public gateway.

- Routes `/ws/interviews/**` to Interview-Service.
- Supports WebSocket connection upgrades.
- Applies authentication during the HTTP handshake.
- Propagates trusted user identity and token-expiration information.
- Keeps the Interview-Service private behind the gateway.

This allows the frontend to establish real-time interview connections without connecting directly to the Interview-Service deployment.

### 6. Asynchronous Service Wake-Up & Readiness Monitoring

Coordinates cold-start wake-up and health monitoring for the backend microservices.

The gateway monitors:

- Authentication-Service
- Resume-RAG-Service
- Interview-Service

Implemented capabilities:

- Initiates asynchronous service health probes.
- Allows concurrent requests to join an ongoing wake-up operation.
- Tracks readiness independently for each downstream service.
- Retries failed health checks using exponential backoff.
- Adds jitter to retry delays.
- Tracks service states through `NOT_STARTED`, `WAKING`, `READY`, and `UNAVAILABLE`.
- Provides a status endpoint for frontend readiness monitoring.

The wake-up process does not require all services to become ready before returning its initial response.

| Response | Meaning |
|---|---|
| `200 OK` | All monitored services are ready |
| `202 Accepted` | Wake-up monitoring is still in progress |

### 7. Health & Readiness Endpoints

| Endpoint | Description |
|---|---|
| `GET /health` | Basic gateway health check |
| `POST /api/system/wakeup` | Initiates or joins asynchronous service wake-up |
| `GET /api/system/wakeup/status` | Returns gateway and downstream service readiness states |
| `GET /health/ready` | Backward-compatible readiness status endpoint |
| `GET /api/csrf` | Provides CSRF token information |
| `GET /actuator/health` | Spring Boot Actuator health endpoint |

Downstream health probes:

- Authentication-Service: `/api/auth/health`
- Resume-RAG-Service: `/health`
- Interview-Service: `/health`

### 8. Request Logging

A reactive logging filter captures request-level information for monitoring and debugging.

Logged details include:

- HTTP method
- Request path
- Resolved downstream route
- HTTP response status
- Request execution duration

Logging is implemented at the gateway layer, allowing request flow and downstream routing to be observed centrally.

---

## Architecture

```mermaid
flowchart TD
    Client["React Frontend"]
    Gateway["TalentPrep API Gateway"]
    Auth["Authentication-Service"]
    Resume["Resume-RAG-Service"]
    Interview["Interview-Service"]
    Redis[("Redis - Token Revocation")]

    Client -->|"REST / HTTPS"| Gateway
    Client -->|"WebSocket / WSS"| Gateway

    Gateway -->|"Authentication APIs"| Auth
    Gateway -->|"Resume & Job APIs"| Resume
    Gateway -->|"Interview APIs"| Interview
    Gateway -->|"WebSocket Forwarding"| Interview

    Gateway -.->|"Token Revocation Checks"| Redis
```

## Request Processing Flow

1. The frontend sends a request to the API Gateway.
2. The gateway removes untrusted identity headers supplied by the client.
3. Public routes are permitted according to the security configuration.
4. Protected requests extract the access token from the authentication cookie.
5. Token revocation is checked against Redis.
6. JWT signature, expiration, and required claims are validated.
7. Trusted user identity headers are injected.
8. The gateway routes the request to the appropriate downstream service.
9. The downstream response is returned to the frontend through the gateway.

---

## Technology Stack

| Technology | Purpose |
|---|---|
| Java 17 | Application language |
| Spring Boot 4.1.1 | Application framework |
| Spring Cloud 2025.1.3 | Cloud and gateway ecosystem |
| Spring Cloud Gateway WebFlux | Reactive API routing |
| Spring WebFlux | Reactive HTTP processing |
| Project Reactor | Reactive execution model |
| WebClient | Downstream health probing |
| Spring Security WebFlux | Reactive security |
| OAuth2 Resource Server | JWT validation infrastructure |
| NimbusReactiveJwtDecoder | JWT signature and validation |
| Spring Data Redis Reactive | Token revocation lookup |
| Spring Boot Actuator | Health and monitoring endpoints |
| Maven | Dependency management and build |

---

## Project Structure

```text
api-gateway/
├── Dockerfile
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/example/api_gateway/
    │   │   ├── ApiGatewayApplication.java
    │   │   ├── config/
    │   │   │   ├── RedisConfig.java
    │   │   │   ├── SecurityConfig.java
    │   │   │   └── WebClientConfig.java
    │   │   ├── controller/
    │   │   │   ├── CsrfController.java
    │   │   │   ├── HealthController.java
    │   │   │   └── ServiceHealthService.java
    │   │   ├── dto/
    │   │   │   ├── ServiceStatusDto.java
    │   │   │   ├── ServiceWakeupState.java
    │   │   │   └── ServiceWakeupStatusResponse.java
    │   │   ├── filter/
    │   │   │   ├── JwtAuthenticationFilter.java
    │   │   │   └── LoggingFilter.java
    │   │   ├── security/
    │   │   │   ├── JwtUtil.java
    │   │   │   └── TokenRevocationStoreUnavailableException.java
    │   │   └── resources/
    │   │       └── application.yml
    │   └── test/
    │       └── java/com/example/api_gateway/
    │           ├── ApiGatewayApplicationTests.java
    │           ├── controller/
    │           │   ├── ServiceHealthServiceTest.java
    │           │   └── WakeupSecurityIntegrationTest.java
    │           ├── filter/
    │            │   └── JwtAuthenticationFilterTest.java
    │            └── security/
    │                └── JwtUtilTest.java
```

---

## Configuration

The gateway is configured through environment variables.

| Variable | Description | Default |
|---|---|---|
| `AUTH_SERVICE_URL` | Authentication-Service URL | `http://localhost:8081` |
| `RESUME_SERVICE_URL` | Resume-RAG-Service URL | `http://localhost:8082` |
| `INTERVIEW_SERVICE_URL` | Interview-Service HTTP URL | `http://localhost:8083` |
| `INTERVIEW_WEBSOCKET_URL` | Interview-Service WebSocket URL | `ws://localhost:8083` |
| `FRONTEND_URL` | Allowed frontend CORS origins | `http://localhost:5173` |
| `JWT_SECRET_KEY` | Shared HS256 JWT signing secret | Required |
| `redis_host` | Redis hostname | `localhost` |
| `redis_port` | Redis port | `6379` |
| `redis_username` | Redis username | Configuration-dependent |
| `redis_password` | Redis password | Configuration-dependent |
| `CSRF_COOKIE_SECURE` | Secure flag for CSRF cookie | `true` |
| `CSRF_COOKIE_SAME_SITE` | SameSite policy | `None` |
| `WAKEUP_CONNECT_TIMEOUT_MS` | Health probe connection timeout | `5000` |
| `WAKEUP_RESPONSE_TIMEOUT_MS` | Health probe response timeout | `15000` |
| `WAKEUP_MAX_MONITORING_SECONDS` | Maximum monitoring period | `540` |
| `WAKEUP_INITIAL_RETRY_DELAY_MS` | Initial retry delay | `3000` |
| `WAKEUP_MAX_RETRY_DELAY_MS` | Maximum retry delay | `15000` |
| `WAKEUP_JITTER_RATIO` | Retry jitter ratio | `0.15` |

For local development over HTTP, the CSRF cookie may require:

```properties
CSRF_COOKIE_SECURE=false
CSRF_COOKIE_SAME_SITE=Lax
```

---

## Local Development

### Prerequisites

- Java 17 or later
- Maven Wrapper
- Redis
- Authentication-Service
- Resume-RAG-Service
- Interview-Service

### Run Tests

```bash
./mvnw test
```

### Build

```bash
./mvnw clean package
```

### Start the Gateway

```bash
./mvnw spring-boot:run
```

Default gateway address:

```text
http://localhost:8080
```

---

## Docker

Build the Docker image:

```bash
docker build -t talentprep-api-gateway .
```

Run the gateway:

```bash
docker run -p 8080:8080 --env-file .env talentprep-api-gateway
```

The Docker image uses Eclipse Temurin 21 for the build and runtime stages.

---

## Related Services

- [TalentPrep Microservices Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- [Authentication-Service](../Authentication-Service/README.md)
- [Resume-RAG-Service](../Resume-RAG-Service/README.md)
- [Interview-Service](../interview-service/README.md)
- [Frontend](../frontend/README.md)
