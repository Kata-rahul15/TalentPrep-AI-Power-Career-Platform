# TalentPrep — Docker & Startup Optimization

> **Merge Commit on `main`:** `5e82db1` (`Merge Docker and startup optimizations across all TalentPrep services`)  
> **Baseline:** Render Free Tier deployments (Dec 11–15, 2026) & restarts (`2026-12-29T18:51–18:58Z`)  
> **Optimized:** Render Free Tier deployments (`2026-12-30 01:09:17 AM IST`, commit `5e82db1`)  
> **Local Image Audit:** Docker Engine `29.6.1` (`linux/amd64`)

This document is the complete public record of the Docker packaging, JVM startup, and service-level initialization optimizations applied across all five TalentPrep backend microservices. Every metric traces directly to an embedded Render screenshot or verified local Docker CLI measurement.

---

## 1. Overview

TalentPrep is an AI-powered career preparation platform built as five Spring Boot microservices deployed as Docker containers on **Render's Free Tier** (backed by Supabase PostgreSQL, Redis, and AI providers). On the free tier, idle instances spin down and cold-start on incoming traffic.

Before optimization:
- Four of the five services took **86–187 seconds** to log `Started <Application> in X seconds` on Render.
- Three services lacked `.dockerignore` files, allowing `.env` files, `target/` build artifacts (`62–189 MB`), and local `uploads/` into Docker build contexts.
- Authentication Service shipped a **full JDK (`eclipse-temurin:17-jdk`)** as its production runtime and hardcoded port `8081` instead of respecting Render's `${PORT}`.
- Payment Service and Resume-RAG Service extracted their Spring Boot JAR inside the **runtime** stage, leaving trapped duplicate `app.jar` layers (**55.9 MB** and **194 MB** dead weight).

This optimization standardized Docker builds and JVM startup settings across all five services and added targeted application-level startup reductions to Resume-RAG Service.

---

## 2. Services Optimized

| Service | Directory | Spring Boot | `pom.xml` Java | Docker Runtime Base | Role & Dependencies |
|---|---|---:|---:|---|---|
| **API Gateway** | `api-gateway/` | `4.1.1` | `17` | `eclipse-temurin:21-jre` | Spring Cloud Gateway (WebFlux) entry point, JWT/CSRF validation, routing (REST + WebSocket), wakeup orchestrator, Redis |
| **Authentication Service** | `Authentication-Service/` | `4.0.3` | `17` | `eclipse-temurin:17-jre-jammy` | Auth, JWT issuance, Google/GitHub OAuth2, Brevo email, PostgreSQL, Redis |
| **Resume-RAG Service** | `Resume-RAG-Service/` | `4.1.0` | `17` | `eclipse-temurin:21-jre` | Resume parsing (Apache Tika), AI analysis (Groq), embeddings (Gemini), PGVector RAG, Supabase Storage, Redis, SerpAPI |
| **Interview Service** | `interview-service/` | `4.1.0` | `17` | `eclipse-temurin:17-jre-jammy` | Live STOMP/WebSocket interviews, Groq AI, OpenFeign resume client, OnlineCompiler code execution, PostgreSQL |
| **Payment Service** | `Payment-Service/` | `4.1.0` | `17` | `eclipse-temurin:17-jre-jammy` | Razorpay billing, subscriptions, quotas, AI usage metering, Flyway (`payment` schema), PostgreSQL |

---

## 3. Optimization Techniques

| Technique | Services | Purpose | Trade-off |
|---|---|---|---|
| **`.dockerignore` build-context filtering** | Added to API Gateway, Auth, Resume-RAG *(already present on Interview & Payment)* | Excludes `.env`, `.env.*`, `target/`, `uploads/`, `.git/`, and IDE files from daemon uploads and cached builder layers | Must keep `!.env.example` allow-listed |
| **Multi-stage Docker builds (JDK → JRE)** | All 5 *(Auth switched from `maven:3.9.11` → `17-jdk` builder and `17-jdk` → `17-jre-jammy` runtime)* | Removes `javac`, Maven, source code, and dev tools from final runtime images | None at runtime; smaller image and attack surface |
| **BuildKit Maven dependency caching** | All 5 (`--mount=type=cache,target=/root/.m2` + `pom.xml` copied before `src/`) | Reuses downloaded `.m2` artifacts across builds without bloating image layers | **Build-time only** — zero effect on runtime startup; `-Dmaven.test.skip=true` requires running tests separately in CI |
| **Builder-stage Spring Boot extraction (`jarmode=tools`)** | All 5 *(fixed Payment & Resume-RAG dead-layer trap)* | Unpacks nested JAR entries into `/app/extracted` inside the builder stage so `app.jar` never enters a runtime layer | Single `COPY /app/extracted` layer invalidates the full app layer when source changes |
| **Application Class Data Sharing (AppCDS)** | Newly added to API Gateway, Auth, Resume-RAG, Interview *(already on Payment)* | Generates `application.jsa` during build via `-Dspring.context.exit=onRefresh` using inline dummy CLI overrides (never stored in `ENV`) and memory-maps it at boot | Adds build time and image disk footprint (`68–132 MB` uncompressed layer); missing required `@Value` props break builds unless overridden inline (e.g., Auth `--brevo.api-key=dummy`) |
| **C1-only JIT (`-XX:TieredStopAtLevel=1`)** | Newly added to API Gateway, Auth, Resume-RAG, Interview *(already on Payment)* | Skips CPU/RAM-heavy C2 optimizing compilation during cold startup on constrained containers | Lower peak steady-state throughput for hot CPU loops (no load-test throughput data collected) |
| **Container-aware heap & lifecycle flags** | All 5 | `MaxRAMPercentage` (`65%` Gateway/Auth, `60%` Resume-RAG/Interview, `75%` Payment), `exec java` as PID 1 for clean `SIGTERM`, dynamic `--server.port=${PORT:-...}`, `-Djava.net.preferIPv4Stack=true` on Resume-RAG | Conservative heap caps leave non-heap headroom at the expense of slightly tighter GC budget; IPv4 flag disables IPv6 inside Resume-RAG JVM |
| **Resume-RAG app-level startup optimizations** | Resume-RAG only (`55d84b5`, `62416cb`, `aeffe0e`) | Removed unused `spring-ai-starter-model-google-genai`; slimmed Apache Tika to core + PDF + Microsoft modules; `@Lazy` secondary `ChatClient` (with `@PostConstruct` key check) + lazy Tika parser/detector; `spring.data.redis.repositories.enabled: false`; `@Async` outbox recovery w/ `ReentrantLock`; parameterized HikariCP/`PGVECTOR_INIT_SCHEMA`/`JPA_DDL_AUTO`; `format_sql: false` in prod | Deferred Tika/Groq client shifts one-time initialization cost to the first matching HTTP request |

*Service-specific fixes also verified:* Authentication Service updated `EXPOSE 8080 → 8081` and added `${PORT:-8081}` (confirmed live on Render port `10000` after deploy), and Interview Service lowered `MaxRAMPercentage` from `75.0` → `60.0` after local baseline RSS hit `504 MiB`.

---

## 4. Before vs After Results

> **Formulas:** `Absolute Change = Before - After` | `Percentage Change = ((Before - After) / Before) × 100` *(negative `%` = reduction/faster/smaller; positive `%` = increase/larger).* Different measurement types are kept strictly separate.

### A. Render Deployment Duration (Build + Rollout — Render Free Tier)

| Service | Before *(Dec 11–15, 2026)* | After *(Dec 30, 2026 — `5e82db1`)* | Absolute Change | % Change |
|---|---:|---:|---:|---:|
| **API Gateway** | `151 s` (`2m 31s`) | `98 s` (`1m 38s`) | `-53 s` | **-35.10%** |
| **Authentication** | `215 s` (`3m 35s`) | `211 s` (`3m 31s`) | `-4 s` | **-1.86%** |
| **Resume-RAG** | `249 s` (`4m 9s`) | `140 s` (`2m 20s`) | `-109 s` | **-43.78%** |
| **Interview** | `194 s` (`3m 14s`) | `153 s` (`2m 33s`) | `-41 s` | **-21.13%** |
| **Payment** *(had AppCDS)* | `142 s` (`2m 22s`) | `119 s` (`1m 59s`) | `-23 s` | **-16.20%** |

### B. Spring Boot Startup Duration (`Started <App> in X seconds` — Render Free Tier)

| Service | Before | After (`5e82db1`) | Absolute Change | % Change |
|---|---:|---:|---:|---:|
| **API Gateway** | `85.994 s` | `20.797 s` | `-65.197 s` | **-75.82%** |
| **Authentication** | `173.207 s` | `42.799 s` | `-130.408 s` | **-75.29%** |
| **Resume-RAG** | `186.796 s` | `42.501 s` | `-144.295 s` | **-77.25%** |
| **Interview** | `173.098 s` | `44.095 s` | `-129.003 s` | **-74.53%** |
| **Payment** *(control — had AppCDS on `main`)* | `56.199 s` | `50.703 s` | `-5.496 s` | **-9.78%** |

*Mean `Started` reduction across the 4 newly-AppCDS services (excluding Payment control): **-75.72%**.*

### C. JVM Process Startup Duration (`process running for Y seconds` — Render Free Tier)

| Service | Before | After (`5e82db1`) | Absolute Change | % Change | Pre-`Started` Gap (`Y − X`) |
|---|---:|---:|---:|---:|---:|
| **API Gateway** | `97.699 s` | `24.491 s` | `-73.208 s` | **-74.93%** | `11.71 s → 3.69 s` (`-68.4%`) |
| **Authentication** | `183.686 s` | `47.088 s` | `-136.598 s` | **-74.36%** | `10.48 s → 4.29 s` (`-59.1%`) |
| **Resume-RAG** | `199.697 s` | `45.717 s` | `-153.980 s` | **-77.11%** | `12.90 s → 3.22 s` (`-75.1%`) |
| **Interview** | `187.283 s` | `48.589 s` | `-138.694 s` | **-74.06%** | `14.19 s → 4.49 s` (`-68.3%`) |
| **Payment** *(control)* | `58.791 s` | `53.178 s` | `-5.613 s` | **-9.55%** | `2.59 s → 2.48 s` (`-4.5%`) |

### D. Health Readiness (Render Free Tier)

Exact HTTP `/health` `200` timestamps were **`Unavailable`** in all Before screenshots. Available log evidence:
- **API Gateway (After):** Render logged `==> Your service is live` at `01:10:55 AM` (same second as `Started 19:40:55.004Z`).
- **Payment Service (After):** Render logged `==> Your service is live` at `01:11:16 AM` (~1 s after `Started 19:41:15.329Z`).
- **Authentication, Resume-RAG, Interview:** `==> Your service is live` banner was outside the captured log scroll window (`Unavailable`). Observed first-request `Started → DispatcherServlet init` deltas shifted from `3.198 s → 0.596 s` (Auth), `2.203 s → 0.496 s` (Resume-RAG), `1.903 s → 1.202 s` (Interview), and `1.402 s → 1.101 s` (Payment).

### E. Docker Image Size (Local Docker Engine `29.6.1`, `linux/amd64`)

| Service | Displayed (`docker images`) Before → After | Displayed % Change | Compressed (`inspect .Size`) Before → After | Compressed % Change | Caveat |
|---|---|---:|---|---:|---|
| **API Gateway** | `Unavailable` → `665 MB` | N/A | `Unavailable` → `190.96 MB` | N/A | No pre-opt local image |
| **Authentication** | `Unavailable` → `674 MB` | N/A | `Unavailable` → `194.29 MB` | N/A | Full JDK removed |
| **Resume-RAG**\* | `1.36 GB` (`1,360 MB`) → `990 MB` | `-27.21%`\* | `498.45 MB` → `323.61 MB` | `-35.08%`\* | *Intermediate AppCDS image, not clean `main`* |
| **Interview** | `729 MB` → `800 MB` | **`+9.74%`** | `248.33 MB` → `254.85 MB` | **`+2.63%`** | `117 MB` uncompressed `application.jsa` layer |
| **Payment** | `708 MB` → `602 MB` | `-14.97%` | `217.83 MB` → `167.53 MB` | `-23.09%` | Dead `55.9 MB` `app.jar` layer removed |

---

## 5. Visual Performance Comparison

![Overall Performance Summary](graphs/overall-summary.png)

![Spring Boot Startup Comparison](graphs/spring-boot-startup.png)

![Render Deployment Duration Comparison](graphs/deployment-duration.png)

![Docker Image Size Comparison](graphs/docker-image-size.png)

---

## 6. Before vs After Evidence

### API Gateway
- **Deploy duration:** `2m 31s` (`151 s`, `30834e0`) → **`1m 38s` (`98 s`, `5e82db1`)** (`-35.10%`)
- **Spring Boot `Started`:** `85.994 s` (`process 97.699 s`) → **`20.797 s` (`process 24.491 s`)** (`-75.82%`)
- **Live banner (After):** `==> Your service is live` appears in the same second (`01:10:55 AM`) as `Started`.

| Before (`dep-dce344m7bikc73df6hm0`) | After (`dep-dcq0opec6qcc73eqjir0`) |
|---|---|
| ![API Gateway Deploy Before](evidence/before/api-gateway/render-deploy-before.png) | ![API Gateway Deploy After](evidence/after/api-gateway/render-deploy-after.png) |
| ![API Gateway Logs Before](evidence/before/api-gateway/render-startup-logs-before.png) | ![API Gateway Logs After](evidence/after/api-gateway/render-startup-logs-after.png) |

### Authentication Service
- **Deploy duration:** `3m 35s` (`215 s`, `c9efc72`) → **`3m 31s` (`211 s`, `5e82db1`)** (`-1.86%`)
- **Spring Boot `Started`:** `173.207 s` (`process 183.686 s`) → **`42.799 s` (`process 47.088 s`)** (`-75.29%`)
- **Config fix verified in logs:** Tomcat moved from hardcoded port `8081` to Render-injected port `10000`.

| Before (`dep-dcgnv6vavr4c73cfnsvg`) | After (`dep-dcq0opec6qcc73eqjhhg`) |
|---|---|
| ![Authentication Deploy Before](evidence/before/authentication-service/render-deploy-before.png) | ![Authentication Deploy After](evidence/after/authentication-service/render-deploy-after.png) |
| ![Authentication Logs Before](evidence/before/authentication-service/render-startup-logs-before.png) | ![Authentication Logs After](evidence/after/authentication-service/render-startup-logs-after.png) |

### Resume-RAG Service
- **Deploy duration:** `4m 9s` (`249 s`, `c9efc72`) → **`2m 20s` (`140 s`, `5e82db1`)** (`-43.78%`)
- **Spring Boot `Started`:** `186.796 s` (`process 199.697 s`) → **`42.501 s` (`process 45.717 s`)** (`-77.25%`)
- **Remaining opportunity visible in logs:** `PgVectorStore` still initializes schema on boot (`19:41:30.584Z`) because `PGVECTOR_INIT_SCHEMA` defaults to `true`.

| Before (`dep-dcgo3c29lscs73dfb42g`) | After (`dep-dcq0op6c6qcc73eqjh5g`) |
|---|---|
| ![Resume-RAG Deploy Before](evidence/before/resume-rag-service/render-deploy-before.png) | ![Resume-RAG Deploy After](evidence/after/resume-rag-service/render-deploy-after.png) |
| ![Resume-RAG Logs Before](evidence/before/resume-rag-service/render-startup-logs-before.png) | ![Resume-RAG Logs After](evidence/after/resume-rag-service/render-startup-logs-after.png) |

### Interview Service
- **Deploy duration:** `3m 14s` (`194 s`, `15f24a1`) → **`2m 33s` (`153 s`, `5e82db1`)** (`-21.13%`)
- **Spring Boot `Started`:** `173.098 s` (`process 187.283 s`) → **`44.095 s` (`process 48.589 s`)** (`-74.53%`)
- **Remaining opportunity visible in screenshot:** `CodingProblemDataInitializer` logs `Question bank sync complete: 4 updated, 0 inserted.` at `01:11:50 AM` (~3.5 s after `Started`).

| Before (`dep-dce246d9fdbs73emtq80`) | After (`dep-dcq0opec6qcc73eqjj30`) |
|---|---|
| ![Interview Deploy Before](evidence/before/interview-service/render-deploy-before.png) | ![Interview Deploy After](evidence/after/interview-service/render-deploy-after.png) |
| ![Interview Logs Before](evidence/before/interview-service/render-startup-logs-before.png) | ![Interview Logs After](evidence/after/interview-service/render-startup-logs-after.png) |

### Payment Service *(Natural Control Group)*
- **Deploy duration:** `2m 22s` (`142 s`, `e84e9e6`) → **`1m 59s` (`119 s`, `5e82db1`)** (`-16.20%`)
- **Spring Boot `Started`:** `56.199 s` (`process 58.791 s`) → **`50.703 s` (`process 53.178 s`)** (`-9.78%`)
- **Why the delta is small:** Payment Service **already** had AppCDS, `jarmode=tools extract`, and `-XX:TieredStopAtLevel=1` on `main`. This branch only moved extraction into the builder stage (eliminating the `55.9 MB` dead `app.jar` layer).

| Before (`dep-dcemn37lk1mc73c3l6e0`) | After (`dep-dcq0opec6qcc73eqji40`) |
|---|---|
| ![Payment Deploy Before](evidence/before/payment-service/render-deploy-before.png) | ![Payment Deploy After](evidence/after/payment-service/render-deploy-after.png) |
| ![Payment Logs Before](evidence/before/payment-service/render-startup-logs-before.png) | ![Payment Logs After](evidence/after/payment-service/render-startup-logs-after.png) |

---

## 7. Engineering Trade-offs

1. **Interview Service image-size increase (AppCDS trade-off):**
   - Displayed (unpacked) image size grew from **`729 MB → 800 MB`** (**`+71 MB` / `+9.74%`**).
   - Compressed registry size grew from **`248.33 MB → 254.85 MB`** (**`+6.52 MB` / `+2.63%`**).
   - Cause: AppCDS writes a **`117 MB` uncompressed** `application.jsa` archive layer, partially offset by a smaller `17-jre-jammy` base OS layer (`50.7 MB` vs `74.8 MB`). Class metadata compresses efficiently over the network, so registry pull overhead stayed small while Render cold startup dropped by **129 s**.
2. **Compressed vs uncompressed image sizes:** Docker's displayed size (`docker images`) reflects unpacked filesystem layers on disk; compressed size (`docker image inspect --format '{{.Size}}'`) better reflects registry storage and network transfer cost. The two metrics are reported separately and never mixed.
3. **C1-only JIT (`-XX:TieredStopAtLevel=1`) vs steady-state throughput:** Stopping tiered compilation at C1 removes expensive C2 compilation during boot on fractional vCPUs, but can reduce peak throughput for CPU-bound hot paths. No load-test throughput or p95 latency benchmarks were collected.
4. **AppCDS build-time overhead:** Generating `application.jsa` runs an extra Spring context refresh during `docker build`, which likely contributed to Authentication Service's deploy duration dropping by only `4 s` (`215 s → 211 s`).
5. **Single `COPY /app/extracted` layer & JDK version drift:** Copying `/app/extracted` as one layer simplifies Dockerfiles but invalidates the full app layer on code edits. API Gateway and Resume-RAG also declare `<java.version>17</java.version>` in `pom.xml` while using JDK/JRE `21` (`+24 MB` JVM layer vs `17-jre-jammy`).
6. **Lazy initialization trade-off (Resume-RAG):** Deferring Apache Tika and `resumeAnalysisChatClient` moves one-time creation cost from startup to the first matching HTTP request (first-request latency not measured).
7. **Container hardening follow-ups:** None of the five Dockerfiles currently define a non-root `USER` or a Docker `HEALTHCHECK` instruction.

---

## 8. Measurement Methodology & Limitations

- **Render deployment duration:** Read directly from the Render deploy summary cards (`DURATION` field, which covers full build + push + rollout). Before deploys spanned Dec 11–15, 2026 with mixed triggers (Auto / Manual / Env Update); After deploys all ran via Auto-Deploy from commit `5e82db1` on Dec 30, 2026 (`1:09:17 AM IST`).
- **Spring Boot & process startup durations:** Extracted directly from the exact Spring Boot log line `Started <Application> in X seconds (process running for Y)`. The derived gap `Y − X` isolates pre-`Started` JVM/classloader/AppCDS overhead.
- **Docker image sizes:** Measured locally on Docker Engine `29.6.1` (`linux/amd64`) using `docker images` (displayed/unpacked) and `docker image inspect --format '{{.Size}}'` (compressed bytes converted to decimal MB).
- **Why these metrics are separate:** Build caching speeds Docker builds, image size affects pull/disk footprint, `Started` measures Spring context initialization, `process running for` adds JVM startup, and Render deploy duration includes the entire CI/CD rollout.
- **Limitations:**
  - **Single-trial observations (`N = 1`)** per service and phase on Render Free Tier — cloud CPU variance and Supabase/Redis RTT fluctuate across runs.
  - **Bundled changes** — individual contributions of AppCDS vs extracted JAR vs `-XX:TieredStopAtLevel=1` (vs Resume-RAG app changes) cannot be separated quantitatively without ablation runs.
  - **Non-equivalent / missing image baselines** — API Gateway and Auth lack pre-optimization local images; Resume-RAG's `1.36 GB` baseline was an intermediate AppCDS build, not clean `main`.
  - **No load-test benchmarks** — startup improvements do not imply steady-state throughput or p95 latency gains.

---

## 9. Conclusion

Combining multi-stage JDK → JRE builds, `.dockerignore` hygiene, builder-stage `jarmode=tools` extraction, AppCDS, `-XX:TieredStopAtLevel=1`, container-aware memory limits, PID 1 `exec`, and dynamic `${PORT}` handling transformed cold starts across TalentPrep's Render Free Tier deployment:

- The four services that newly received the extracted-JAR + AppCDS + C1-JIT bundle dropped from **`86–187 s` to `20.8–44.1 s`** (`-74.5%` to `-77.2%` `Started`; pre-`Started` gap down `59–75%`).
- Payment Service served as a natural **control group** (already running AppCDS + C1 JIT on `main`), changing only **`56.2 s → 50.7 s`** while shedding **`55.9 MB`** of dead `app.jar` layer (`-23.1%` compressed image size).
- Interview Service demonstrated a clear, quantified trade-off: **`+6.52 MB` compressed (`+71 MB` displayed)** for **`-129.0 s`** faster Render cold startup.
- Authentication Service's runtime port mismatch was eliminated in production (moving from `8081` to Render-injected `10000`), and `.env` / `target/` / `uploads/` files are now excluded from all five Docker build contexts.

**Clear next optimization targets revealed by the post-optimization logs:** setting `PGVECTOR_INIT_SCHEMA=false` in Resume-RAG production, eliminating unconditional 4× coding-problem updates in Interview Service, lowering Authentication Service's `hikari.minimum-idle` (`5` → `2`), and disabling `open-in-view` where safe.
