# TalentPrep Frontend (`TalentForgeAI`)

Single-page web application for the TalentPrep career preparation platform, built with React 19, TypeScript, Vite 8, Tailwind CSS v4, React Router, TanStack Query v5, Axios, STOMP.js, and Monaco Editor.

The frontend communicates exclusively with the [API Gateway](../api-gateway/README.md) using `HttpOnly` cookie sessions (`withCredentials: true`), double-submit CSRF tokens, and STOMP-over-WebSocket connections for live interview sessions.

## Role in TalentPrep Architecture

```mermaid
flowchart LR
    Browser["React 19 SPA (:5173)"]
    Gateway["API Gateway (:8080)"]
    Auth["Authentication-Service (:8081)"]
    Resume["Resume-RAG-Service (:8082)"]
    Interview["Interview-Service (:8083)"]

    Browser -->|"REST (Axios + CSRF + Cookies)"| Gateway
    Browser -->|"WSS / WS (STOMP /ws/interviews)"| Gateway
    Gateway --> Auth
    Gateway --> Resume
    Gateway --> Interview
```

- **Single Entry Point (`src/core/config/api.ts`):** Derives `CSRF_URL` (`/api/csrf`), `AUTH_BASE_URL` (`/api/auth`), `RESUME_BASE_URL` (`/api/resumes`), `INTERVIEW_BASE_URL` (`/api/interviews`), and `INTERVIEW_WS_URL` (`/ws/interviews`) from `VITE_API_BASE_URL` (with optional `VITE_INTERVIEW_WS_URL` override).
- **Gateway Security Integration (`src/core/api/apiClient.ts`, `csrfManager.ts`):**
  - Strips any accidentally supplied identity or internal headers (`X-Authenticated-User-Id`, `X-User-Id`, `X-Internal-Service-Token`, etc.) before sending requests.
  - Fetches and caches the CSRF token in memory from `GET /api/csrf` and attaches `X-XSRF-TOKEN` to `POST`, `PUT`, `PATCH`, and `DELETE` requests, with single-retry recovery on CSRF 403 rejections.
  - Performs single-flight 401 token refresh via `POST /api/auth/refresh` and dispatches `auth-unauthorized` only on explicit authentication failures (`401`/`403`/`400`), preserving user state during transient `502`/`503`/`504` outages.

## Implemented Features

### Authentication and Service Readiness

- **Service Wake-Up (`ReadinessAuthGuard`, `ServiceWakeupScreen`, `healthService.ts`):** Before showing guest authentication screens, triggers `POST /api/system/wakeup` and polls `GET /api/system/wakeup/status` until `gateway`, `auth`, `resume`, and `interview` report `READY`.
- **Auth Flows (`src/features/auth/`, `src/core/auth/authService.tsx`):** Registration (`/signup`), email OTP verification (`/verify-otp`), login (`/login`), forgot/reset password (`/forgot-password`, `/reset-password`), Google and GitHub OAuth2 callback handling (`/oauth/success`, `/oauth/callback`), session restoration via `GET /api/auth/profile`, and protected/public route guards.

### Resume Intelligence and Resume Builder (`src/features/resume/`)

- **Upload and Processing (`ResumeUpload`, `ResumeProcessingModal`):** Uploads `PDF`/`DOCX` files to `POST /api/resumes/upload` with upload progress tracking and polls processing status (`useResume`).
- **Dashboard, Details, and ATS Evaluation (`ResumeDashboard`, `ResumeDetails`, `ResumeEvaluation`):** Displays parsed profile sections, overview insights, and persisted ATS scores/recommendations.
- **Job Matching (`JobMatch`):** Persists job descriptions (`POST /api/job-descriptions`), starts async matching (`POST /api/resumes/{resumeId}/match`), and polls match status.
- **Resume Builder (`ResumeBuilder`):** Section-based editor (Personal Info, Summary, Experience, Education, Skills, Projects, Certifications, Achievements, Custom Sections) with section ordering/visibility, 6 templates (`Classic`, `Contemporary`, `Executive`, `Minimal`, `Modern`, `Technical`), undo/redo, `localStorage` draft recovery, backend load/save (`/api/resumes/{resumeId}/builder`), and PDF export via `jsPDF` + `html2canvas`.
- **Resume Chat (`ResumeChat`):** Interactive chat backed by `resumeApi.chat` (`POST /api/resumes/{resumeId}/agent/chat`).

### Job Discovery and AI Career Agent

- **Job Explorer (`src/features/jobs/pages/Jobs.tsx`):** Supports personalized **AI Find Jobs for Me** (`GET /api/resumes/jobs/for-me`), manual role/location/recency search (`GET /api/resumes/jobs/search`), job detail inspection (`GET /api/resumes/jobs/{jobId}`), and skill matching against the candidate's active resume.
- **AI Career Agent (`src/features/career-agent/pages/AIAgent.tsx`):** Multi-tab workspace combining tool-using Career Agent chat (`POST /api/resumes/{resumeId}/agent/chat` with `toolTrace` display and conversation clearing), inline job discovery, and job-description matching.

### AI Video Interview Studio (`src/features/interview/`)

- **Landing & Setup (`InterviewLandingPage`, `InterviewSetupPage`):** Curated practice tracks (`Technical`, `System Design`, `Coding`, `HR`), past interview history (`GET /api/interviews/history`), resume-prefilled setup (`GET /api/interviews/setup`), round/difficulty/duration selection, and idempotent session creation (`POST /api/interviews`).
- **Live Interview Room (`InterviewRoomPage`):**
  - Pre-interview device check (`InterviewDeviceSetup`): webcam preview, microphone level meter via Web Audio API, and speaker test.
  - Split room layout with AI interviewer panel (`AIInterviewerPanel`, `InterviewerAvatar`), candidate camera panel (`CandidateVideoPanel`) with hardware video track stop/re-acquisition on camera toggle, and interactive workspace.
  - Real-time STOMP-over-WebSocket channel (`InterviewWebSocketClient`, `useInterviewWebSocket`) connecting to `/ws/interviews`, subscribing to `/user/queue/interviews/events`, publishing commands to `/app/interviews/{sessionId}/commands`, and reconciling state via `GET /api/interviews/{id}/current-state` on reconnect.
  - Synchronized startup sequence (`GREETING` -> `TRANSITION` -> `FIRST_QUESTION` -> `LISTENING`) with browser Web Speech API TTS (`useSpeechSynthesis`) and continuous/interim STT (`useSpeechRecognition`) plus manual text editing fallback.
  - **Coding Rounds (`CodingInterviewWorkspace`):** Embedded Monaco Editor (`@monaco-editor/react`) supporting Java, Python, C++, JavaScript, and TypeScript, with sample test execution (`POST /api/interviews/{id}/code/run`) and full visible + hidden judging (`POST /api/interviews/{id}/code/submit`).
  - **System Design Rounds (`SystemDesignWorkspace`):** Expandable architecture whiteboard alongside conversation controls.
- **Post-Interview Views:** Performance report (`InterviewReportPage`), full turn-by-turn transcript (`InterviewTranscriptPage`), and detailed review (`InterviewReviewPage`).
- **Preview Route:** Standalone coding workspace preview at `/interview-preview` (`CodingInterviewPreviewPage`).

> Note: Interview voice interaction in `InterviewRoomPage` uses browser-side Web Speech API speech recognition (`useSpeechRecognition`) and submits text answers via `SUBMIT_ANSWER` / `POST /api/interviews/{id}/answers`. Although `interviewApi.ts` defines a `submitVoiceAnswer` helper targeting `/api/interviews/{id}/voice-answer`, that endpoint is not implemented in `interview-service`.

## Application Routes

| Route | Access | Component |
|---|---|---|
| `/` | Public | `Landing` |
| `/login`, `/signup`, `/verify-otp`, `/forgot-password`, `/reset-password` | Public + `ReadinessAuthGuard` | Auth pages |
| `/oauth/success`, `/oauth/callback` | Public | `OAuthCallback` |
| `/privacy-policy`, `/terms-and-conditions`, `/help`, `/faq` | Public | Legal & Help pages |
| `/interview-preview` | Public | `CodingInterviewPreviewPage` |
| `/home`, `/profile`, `/settings` | Protected | `Home`, `Profile` |
| `/agent`, `/jobs` | Protected | `AIAgent`, `Jobs` |
| `/resume`, `/resume/upload`, `/resume/builder`, `/resume/details`, `/resume/evaluation`, `/resume/job-match`, `/resume/chat` | Protected | Resume module pages inside `ResumeLayout` |
| `/interview`, `/interview/setup`, `/interview/:sessionId`, `/interview/:sessionId/report`, `/interview/:sessionId/review`, `/interview/:sessionId/transcript` | Protected | Interview module pages |
| `/admin`, `/admin/users`, `/admin/users/:userId`, `/admin/billing`, `/admin/subscriptions`, `/admin/ai-usage`, `/admin/analytics`, `/admin/services`, `/admin/audit-logs`, `/admin/settings` | Admin (`ROLE_ADMIN`) | Dedicated `AdminLayout` console (`AdminRoute` renders 403 Access Denied for non-admins) |
| `*` | Fallback | `NotFound` |

### Admin Console & Role-Based Routing (`src/features/admin/`, `src/features/billing/`)
- **Login Redirects:** `Login.tsx`, `OAuthCallback.tsx`, and `PublicRoute` redirect `ROLE_ADMIN` accounts to `/admin` and `ROLE_USER` accounts to `/home`.
- **Gateway-Only Client:** `adminApi.ts` and `billingApi.ts` communicate exclusively through `apiClient.ts` (`VITE_API_BASE_URL`) using `HttpOnly` cookies and CSRF tokens.
- **Capabilities:** Overview KPIs & trend charts, user search/filters/block/suspend/role/delete controls with confirmation & audit-reason modals, user detail view, Razorpay billing & CSV export, subscriptions management, AI usage & cost breakdown, platform analytics, microservice health monitor, combined Auth + Billing audit logs, and platform settings / plan quota editor.

## Technology Stack

- **Core:** React `19.2.6`, TypeScript `~6.0.2`, Vite `8.0.12`, React Router `7.17.0`
- **Styling & Animation:** Tailwind CSS `4.3.1` (`@tailwindcss/vite`), `clsx`, `tailwind-merge`, `lucide-react`, `framer-motion`, `gsap`, `three`
- **Data Fetching & Forms:** `@tanstack/react-query` `5.101.4`, `axios` `1.18.0`, `react-hook-form`, `@hookform/resolvers`, `zod`
- **Interview & Export:** `@stomp/stompjs` `7.5.0`, `@monaco-editor/react` `4.7.0`, `jspdf`, `html2canvas`

## Project Structure

```text
frontend/
├── .env.example
├── index.html
├── package.json
├── tsconfig.json
├── vercel.json
├── vite.config.ts
└── src/
    ├── main.tsx
    ├── app/
    │   ├── App.tsx
    │   └── router/AppRoutes.tsx
    ├── core/
    │   ├── api/
    │   │   ├── apiClient.ts
    │   │   └── csrfManager.ts
    │   ├── auth/authService.tsx
    │   ├── config/api.ts
    │   └── health/
    │       ├── ServiceReadinessContext.tsx
    │       ├── healthService.ts
    │       ├── serviceReadinessState.ts
    │       └── useServiceReadiness.ts
    ├── features/
    │   ├── auth/           # Login, Signup, OTP, Password Reset, OAuthCallback
    │   ├── career-agent/   # AIAgent page
    │   ├── home/           # Authenticated dashboard Home
    │   ├── interview/      # Pages, room components, STOMP service, speech hooks, __tests__
    │   ├── jobs/           # Jobs explorer page
    │   ├── landing/        # Landing sections, HelpCenter, PrivacyPolicy, Terms
    │   ├── profile/        # User Profile & Settings
    │   └── resume/         # Upload, Builder, Templates, Evaluation, JobMatch, ResumeChat
    ├── shared/
    │   ├── components/
    │   │   ├── common/     # ErrorBoundary, ServiceWakeupScreen, TalentPrepLogo
    │   │   └── layout/     # AuthenticatedLayout, Navbar, AppSidebar, Toast, Footer
    │   ├── pages/NotFound.tsx
    │   └── utils/utils.ts
    └── styles/
        ├── App.css
        └── index.css
```

## Configuration

Copy `.env.example` to `.env`:

```dotenv
VITE_API_BASE_URL=http://localhost:8080
VITE_INTERVIEW_WS_URL=ws://localhost:8080/ws/interviews
```

| Variable | Description | Default |
|---|---|---|
| `VITE_API_BASE_URL` | Base URL of the TalentPrep API Gateway (also falls back to `VITE_API_GATEWAY_URL` or `VITE_AUTH_BASE_URL`) | `http://localhost:8080` |
| `VITE_INTERVIEW_WS_URL` | Optional explicit WebSocket URL for STOMP interview sessions | Derived from `VITE_API_BASE_URL` as `ws(s)://<host>/ws/interviews` |

Never place secrets or API keys in `VITE_*` variables, as Vite bundles them into client-side JavaScript.

## Local Development, Testing, and Deployment

### Prerequisites

- Node.js (compatible with Vite 8 / React 19) and npm
- Running TalentPrep API Gateway and backend services

### Commands

```bash
npm install
npm run dev
```

Build and lint:

```bash
npm run build
npm run lint
npm run preview
```

Run the interview room and voice state-machine unit/mock tests (Node built-in test runner, 34 tests):

```bash
node --test src/features/interview/__tests__/videoInterviewRoom.test.mjs src/features/interview/__tests__/voiceInterview.test.mjs
```

### Deployment

`vercel.json` configures SPA client-side routing rewrites (`/(.*)` -> `/index.html`) for Vercel deployments. Set `VITE_API_BASE_URL` (and optionally `VITE_INTERVIEW_WS_URL`) to the deployed HTTPS/WSS API Gateway URLs in your hosting environment.

## Related Repositories

- Frontend Repository: [Kata-rahul15/TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)
- Backend Microservices Monorepo: [Kata-rahul15/TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- Backend Services: [API Gateway](../api-gateway/README.md), [Authentication-Service](../Authentication-Service/README.md), [Resume-RAG-Service](../Resume-RAG-Service/README.md), [interview-service](../interview-service/README.md)
