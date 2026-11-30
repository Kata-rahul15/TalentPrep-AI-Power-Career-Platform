# TalentPrep API Gateway

Reactive ingress gateway for the TalentPrep microservices platform, built with Java, Spring Boot, Spring Cloud Gateway (WebFlux), Spring Security, Reactive Redis, and WebClient.

The gateway acts as the single public backend entry point for the React frontend. It routes HTTP and WebSocket traffic to downstream services, enforces double-submit CSRF protection, validates HttpOnly JWT access cookies against a Redis revocation store, propagates sanitized user identity headers, and coordinates asynchronous wake-up and readiness probing across backend services.

## Role in TalentPrep Architecture

```mermaid
flowchart LR
    Client["React Frontend (:5173)"]
    Gateway["API Gateway (:8080)"]
    Auth["Authentication-Service (:8081)"]
    Resume["Resume-RAG-Service (:8082)"]
    Interview["Interview-Service (:8083)"]
    Redis[("Redis (:6379)")]

    Client -->|"HTTPS REST + WSS (/ws/interviews)"| Gateway
    Gateway -->|"/api/auth/**"| Auth
    Gateway -->|"/api/resumes/**, /api/job-descriptions/**"| Resume
    Gateway -->|"/api/interviews/**, /ws/interviews/**"| Interview
    Gateway -.->|"Check blacklist :<token>"| Redis
```

## Implemented Features

### Request and WebSocket Routing

Routes configured in `application.yml` (default port `8080`):

| Route ID | Path Predicate | Target Environment Variable | Default Target |
|---|---|---|---|
| `auth-service` | `/api/auth/**` | `AUTH_SERVICE_URL` | `http://localhost:8081` |
| `resume-service` | `/api/resumes/**` | `RESUME_SERVICE_URL` | `http://localhost:8082` |
| `job-description-service` | `/api/job-descriptions/**` | `RESUME_SERVICE_URL` | `http://localhost:8082` |
| `interview-service` | `/api/interviews,/api/interviews/**` | `INTERVIEW_SERVICE_URL` | `http://localhost:8083` |
| `interview-websocket-service` | `/ws/interviews,/ws/interviews/**` | `INTERVIEW_WEBSOCKET_URL` | `ws://localhost:8083` |

### JWT Authentication and Fail-Closed Revocation

Implemented in `JwtAuthenticationFilter` (`Ordered` `-100`) and `JwtUtil`:

- Strips any caller-supplied identity headers before evaluating trust: `X-Authenticated-User-Id`, `X-Authenticated-User-Email`, `X-User-Id`, `X-User-Email`, and `X-Authenticated-Token-Expires-At`.
- Permits `OPTIONS` preflight requests and public paths: `/api/auth/**`, `/api/csrf`, `/api/system/wakeup`, `/api/system/wakeup/status`, `/health`, `/health/ready`, `/actuator/health`, and `/actuator/**`.
- Protects all other HTTP routes as well as WebSocket HTTP upgrade handshakes (`/ws/interviews/**`).
- Extracts the JWT from the `AccessToken` (or `accessToken`) cookie.
- Checks Redis for token revocation using key `blacklist :<token>`.
- **Fail-closed behavior:** If Redis is unconfigured or unreachable, `JwtUtil` throws `TokenRevocationStoreUnavailableException` and the filter responds with `503 Service Unavailable`.
- Verifies HS256 signature and expiration using `NimbusReactiveJwtDecoder`, and requires a non-blank `sub` (email) and a valid UUID `userId` claim.
- Injects trusted headers for downstream services:
  - `X-Authenticated-User-Id` and `X-User-Id`
  - `X-Authenticated-User-Email` and `X-User-Email`
  - `X-Authenticated-Token-Expires-At` (JWT `exp` epoch seconds, used by Interview-Service for WebSocket session expiration)

### CSRF Protection and CORS

Implemented in `SecurityConfig` and `CsrfController`:

- Uses `CookieServerCsrfTokenRepository.withHttpOnlyFalse()` (`XSRF-TOKEN` cookie, `Path=/`, configurable `Secure` and `SameSite`) and `ServerCsrfTokenRequestAttributeHandler`.
- Exposes `GET /api/csrf` returning `headerName`, `parameterName`, and `token`.
- Enforces CSRF validation on all state-changing HTTP methods (`POST`, `PUT`, `PATCH`, `DELETE`), exempting safe methods (`GET`, `HEAD`, `TRACE`, `OPTIONS`) and `POST /api/system/wakeup`.
- Configures CORS for comma-separated `FRONTEND_URL` origins with `allowCredentials = true` and allowed headers `Content-Type`, `Authorization`, `Idempotency-Key`, `X-XSRF-TOKEN`, `X-XSRF-Token`, `X-Requested-With`, `Accept`, and `Origin`.

### Service Wake-Up and Readiness Monitoring

Implemented in `HealthController` and `ServiceHealthService`:

| Method | Path | Behavior |
|---|---|---|
| `GET` | `/health` | Returns gateway health string (`200 OK`) |
| `POST` | `/api/system/wakeup` | Starts or joins async wake-up probes for Auth, Resume, and Interview services (`200 OK` if all ready, `202 Accepted` otherwise) |
| `GET` | `/api/system/wakeup/status` | Read-only snapshot of `gateway`, `auth`, `resume`, and `interview` states (`NOT_STARTED`, `WAKING`, `READY`, `UNAVAILABLE`) |
| `GET` | `/health/ready` | Backward-compatible alias for the read-only readiness snapshot |
| `GET` | `/actuator/health` | Spring Boot Actuator health endpoint (`health,info,gateway` exposed) |

Downstream probe URLs:
- Auth: `${AUTH_SERVICE_URL}/api/auth/health`
- Resume: `${RESUME_SERVICE_URL}/health`
- Interview: `${INTERVIEW_SERVICE_URL}/health`

Probes run asynchronously with exponential backoff and jitter until `2xx` (`READY`) or `max-monitoring-seconds` elapses (`UNAVAILABLE`).

### Request Logging

`LoggingFilter` (`Ordered.LOWEST_PRECEDENCE`) logs the HTTP method, request path, resolved downstream route URI, status code, and execution duration in milliseconds.

## Technology Stack

- **Language & Runtime:** Java 17 (`pom.xml`), Eclipse Temurin 21 (`Dockerfile`)
- **Framework:** Spring Boot `4.1.1`, Spring Cloud `2025.1.3`
- **Gateway & Reactive:** Spring Cloud Gateway Server WebFlux, Spring WebFlux, Project Reactor, WebClient
- **Security:** Spring Security WebFlux, Spring Security OAuth2 Resource Server (`NimbusReactiveJwtDecoder`, HS256)
- **Cache / Revocation Store:** Spring Data Redis Reactive
- **Observability:** Spring Boot Actuator
- **Build:** Maven Wrapper (`./mvnw`)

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
    │   │   └── security/
    │   │       ├── JwtUtil.java
    │   │       └── TokenRevocationStoreUnavailableException.java
    │   └── resources/
    │       └── application.yml
    └── test/
        └── java/com/example/api_gateway/
            ├── ApiGatewayApplicationTests.java
            ├── controller/
            │   ├── ServiceHealthServiceTest.java
            │   └── WakeupSecurityIntegrationTest.java
            ├── filter/
            │   └── JwtAuthenticationFilterTest.java
            └── security/
                └── JwtUtilTest.java
```

## Configuration

| Variable | Description | Default |
|---|---|---|
| `AUTH_SERVICE_URL` | Authentication-Service base URL | `http://localhost:8081` |
| `RESUME_SERVICE_URL` | Resume-RAG-Service base URL | `http://localhost:8082` |
| `INTERVIEW_SERVICE_URL` | Interview-Service HTTP base URL | `http://localhost:8083` |
| `INTERVIEW_WEBSOCKET_URL` | Interview-Service WebSocket URL | `ws://localhost:8083` |
| `FRONTEND_URL` | Comma-separated allowed CORS origins | `http://localhost:5173` |
| `JWT_SECRET_KEY` / `jwt_secret_key` | HS256 secret shared with Authentication-Service | Empty (must be set) |
| `redis_host` | Redis hostname | `localhost` |
| `redis_port` | Redis port | `6379` |
| `redis_username` | Redis username | Required by YAML (`spring.data.redis.username`) |
| `redis_password` | Redis password | Required by YAML (`spring.data.redis.password`) |
| `CSRF_COOKIE_SECURE` | `Secure` flag on `XSRF-TOKEN` cookie | `true` |
| `CSRF_COOKIE_SAME_SITE` | `SameSite` policy on `XSRF-TOKEN` cookie | `None` |
| `WAKEUP_CONNECT_TIMEOUT_MS` | Downstream health probe connect timeout | `5000` |
| `WAKEUP_RESPONSE_TIMEOUT_MS` | Downstream health probe response timeout | `15000` |
| `WAKEUP_MAX_MONITORING_SECONDS` | Max wake-up monitoring window | `540` |
| `WAKEUP_INITIAL_RETRY_DELAY_MS` | Initial retry backoff delay | `3000` |
| `WAKEUP_MAX_RETRY_DELAY_MS` | Max retry backoff delay | `15000` |
| `WAKEUP_JITTER_RATIO` | Backoff jitter ratio | `0.15` |

For local HTTP development (`http://localhost:5173`), set `CSRF_COOKIE_SECURE=false` and `CSRF_COOKIE_SAME_SITE=Lax` if your browser rejects `SameSite=None` cookies over plain HTTP.

## Local Development and Build

### Prerequisites

- Java 17+
- Redis instance reachable on configured `redis_host`:`redis_port`
- Downstream services (`Authentication-Service`, `Resume-RAG-Service`, `interview-service`) running or reachable

### Run Tests and Build

```bash
./mvnw test
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The gateway listens on `http://localhost:8080` by default.

### Docker Deployment

`Dockerfile` builds an executable JAR using `eclipse-temurin:21-jdk` and runs it on `eclipse-temurin:21-jre`, binding to `-Dserver.port=${PORT:-8080}`.

```bash
docker build -t talentprep-api-gateway .
docker run -p 8080:8080 --env-file .env talentprep-api-gateway
```

## Related Repositories

- Backend Monorepo: [Kata-rahul15/TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- Frontend Client: [Kata-rahul15/TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)
- Sibling Services: [Authentication-Service](../Authentication-Service/README.md), [Resume-RAG-Service](../Resume-RAG-Service/README.md), [interview-service](../interview-service/README.md), [frontend](../frontend/README.md)
