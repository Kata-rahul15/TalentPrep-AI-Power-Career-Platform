import React from 'react'
import { BrowserRouter, Routes, Route, Navigate, useNavigate, useLocation } from 'react-router-dom'
import Landing from '@/features/landing/pages/Landing'
import Login from '@/features/auth/pages/Login'
import Signup from '@/features/auth/pages/Signup'
import VerifyOtp from '@/features/auth/pages/VerifyOtp'
import ForgotPassword from '@/features/auth/pages/ForgotPassword'
import ResetPassword from '@/features/auth/pages/ResetPassword'
import Home from '@/features/home/pages/Home'
import Profile from '@/features/profile/pages/Profile'
import AIAgent from '@/features/career-agent/pages/AIAgent'
import Jobs from '@/features/jobs/pages/Jobs'
import { AuthProvider, useAuth, isAdminUser, getDefaultRouteForUser } from '@/core/auth/authService'
import AuthenticatedLayout from '@/shared/components/layout/AuthenticatedLayout'
import { ResumeProvider } from '@/features/resume/context/ResumeContext'
import ErrorBoundary from '@/shared/components/common/ErrorBoundary'

// Resume module
import ResumeLayout from '@/features/resume/components/ResumeLayout'
import ResumeDashboard from '@/features/resume/pages/ResumeDashboard'
import ResumeUpload from '@/features/resume/pages/ResumeUpload'
import ResumeBuilder from '@/features/resume/pages/ResumeBuilder'
import ResumeDetails from '@/features/resume/pages/ResumeDetails'
import ResumeEvaluation from '@/features/resume/pages/ResumeEvaluation'
import JobMatch from '@/features/resume/pages/JobMatch'
import ResumeChat from '@/features/resume/pages/ResumeChat'

// Interview module
import InterviewLandingPage from '@/features/interview/pages/InterviewLandingPage'
import InterviewSetupPage from '@/features/interview/pages/InterviewSetupPage'
import InterviewRoomPage from '@/features/interview/pages/InterviewRoomPage'
import CodingInterviewPreviewPage from '@/features/interview/pages/CodingInterviewPreviewPage'
import InterviewReportPage from '@/features/interview/pages/InterviewReportPage'
import InterviewTranscriptPage from '@/features/interview/pages/InterviewTranscriptPage'
import InterviewReviewPage from '@/features/interview/pages/InterviewReviewPage'

// Billing & Admin module
import BillingDashboardPage from '@/features/billing/pages/BillingDashboardPage'
import PlansPricingPage from '@/features/billing/pages/PlansPricingPage'
import PaymentResultPage from '@/features/billing/pages/PaymentResultPage'
import PaymentHistoryPage from '@/features/billing/pages/PaymentHistoryPage'
import UsageDashboardPage from '@/features/billing/pages/UsageDashboardPage'
import AdminBillingPage from '@/features/billing/pages/AdminBillingPage'
import AdminOverviewPage from '@/features/admin/pages/AdminOverviewPage'
import AdminUsersPage from '@/features/admin/pages/AdminUsersPage'
import AdminUserDetailPage from '@/features/admin/pages/AdminUserDetailPage'
import AdminSubscriptionsPage from '@/features/admin/pages/AdminSubscriptionsPage'
import AdminAiUsagePage from '@/features/admin/pages/AdminAiUsagePage'
import AdminAnalyticsPage from '@/features/admin/pages/AdminAnalyticsPage'
import AdminServicesHealthPage from '@/features/admin/pages/AdminServicesHealthPage'
import AdminAuditLogsPage from '@/features/admin/pages/AdminAuditLogsPage'
import AdminSettingsPage from '@/features/admin/pages/AdminSettingsPage'
import AdminAccessDeniedPage from '@/features/admin/pages/AdminAccessDeniedPage'

import OAuthCallback from '@/features/auth/pages/OAuthCallback'
import PrivacyPolicy from '@/features/landing/pages/PrivacyPolicy'
import TermsAndConditions from '@/features/landing/pages/TermsAndConditions'
import HelpCenter from '@/features/landing/pages/HelpCenter'
import NotFound from '@/shared/pages/NotFound'
import { ServiceReadinessProvider } from '@/core/health/ServiceReadinessContext'
import { useServiceReadiness } from '@/core/health/useServiceReadiness'
import ServiceWakeupScreen from '@/shared/components/common/ServiceWakeupScreen'

// Guard for authenticated screens
function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const { user, loading, authStatus, authError, retrySessionCheck } = useAuth()

  if (loading || authStatus === 'loading') {
    return (
      <div className="min-h-screen bg-slate-50 dark:bg-slate-950 flex flex-col items-center justify-center gap-3">
        <div className="w-8 h-8 border-3 border-[#080908] dark:border-[#FAF8F3] border-t-transparent rounded-full animate-spin" />
        <p className="text-xs font-semibold text-[#2C2E2B] dark:text-[#E2DFD7]">
          Restoring your session...
        </p>
      </div>
    )
  }

  if (authStatus === 'service_unavailable' && !user) {
    return (
      <div className="min-h-screen bg-slate-50 dark:bg-slate-950 flex items-center justify-center p-4">
        <div className="w-full max-w-md bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 rounded-2xl p-6 text-center space-y-4 shadow-sm">
          <h2 className="font-heading font-bold text-lg text-slate-900 dark:text-white">
            Service Temporarily Unavailable
          </h2>
          <p className="text-xs text-[#2C2E2B] dark:text-[#E2DFD7] leading-relaxed">
            {authError || 'We could not reach the authentication gateway right now. Your session has not been logged out.'}
          </p>
          <button
            type="button"
            onClick={() => retrySessionCheck()}
            className="inline-flex items-center justify-center px-5 py-2.5 rounded-lg bg-[#CDF22B] hover:bg-[#BCE01E] text-[#080908] text-xs font-bold transition-colors cursor-pointer"
          >
            Retry Connection
          </button>
        </div>
      </div>
    )
  }

  if (!user || authStatus === 'unauthenticated') {
    return <Navigate to="/login" replace />
  }

  return (
    <ResumeProvider>
      <AuthenticatedLayout>
        <ErrorBoundary>{children}</ErrorBoundary>
      </AuthenticatedLayout>
    </ResumeProvider>
  )
}

function AdminRoute({ children }: { children: React.ReactNode }) {
  const { user, loading, authStatus, authError, retrySessionCheck } = useAuth()

  if (loading || authStatus === 'loading') {
    return (
      <div className="min-h-screen bg-[#FAF8F3] dark:bg-[#080908] flex flex-col items-center justify-center gap-3">
        <div className="w-8 h-8 border-3 border-[#080908] dark:border-[#FAF8F3] border-t-transparent rounded-full animate-spin" />
        <p className="text-xs font-semibold text-[#2C2E2B] dark:text-[#E2DFD7]">
          Verifying administrator session...
        </p>
      </div>
    )
  }

  if (authStatus === 'service_unavailable' && !user) {
    return (
      <div className="min-h-screen bg-[#FAF8F3] dark:bg-[#080908] flex items-center justify-center p-4">
        <div className="w-full max-w-md bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621] rounded-2xl p-6 text-center space-y-4">
          <h2 className="font-heading font-bold text-lg">Service Temporarily Unavailable</h2>
          <p className="text-xs text-[#383B36] dark:text-[#BDB9AF]">{authError}</p>
          <button
            type="button"
            onClick={() => retrySessionCheck()}
            className="px-5 py-2.5 rounded-lg bg-[#CDF22B] text-[#080908] text-xs font-bold cursor-pointer"
          >
            Retry Connection
          </button>
        </div>
      </div>
    )
  }

  if (!user || authStatus === 'unauthenticated') {
    return <Navigate to="/login" replace />
  }

  if (!isAdminUser(user)) {
    return <AdminAccessDeniedPage />
  }

  return <ErrorBoundary>{children}</ErrorBoundary>
}

// Guard for guest-only screens (Login, Signup, etc.)
function PublicRoute({ children }: { children: React.ReactNode }) {
  const { user, loading, authStatus } = useAuth()

  if (loading || authStatus === 'loading') {
    return (
      <div className="min-h-screen bg-[#FAF8F3] dark:bg-[#080908] flex items-center justify-center">
        <div className="w-8 h-8 border-3 border-[#080908] dark:border-[#FAF8F3] border-t-transparent rounded-full animate-spin" />
      </div>
    )
  }

  if (user) {
    return <Navigate to={getDefaultRouteForUser(user)} replace />
  }

  return <>{children}</>
}

// Service readiness guard for authentication entry routes (pre-login only)
function ReadinessAuthGuard({ children }: { children: React.ReactNode }) {
  const navigate = useNavigate()
  const location = useLocation()
  const { user, authStatus } = useAuth()
  const isAuthenticated = authStatus === 'authenticated' && Boolean(user)
  const readiness = useServiceReadiness(!isAuthenticated)

  const allServicesReady =
    isAuthenticated ||
    (readiness.isReady &&
      readiness.gatewayStatus === 'connected' &&
      readiness.authStatus === 'ready' &&
      readiness.resumeStatus === 'ready' &&
      readiness.interviewStatus === 'ready')

  const wasWaitingRef = React.useRef(!allServicesReady)
  const hasRedirectedRef = React.useRef(false)

  React.useEffect(() => {
    if (isAuthenticated) {
      return
    }
    if (!allServicesReady) {
      wasWaitingRef.current = true
      return
    }
    if (wasWaitingRef.current && !hasRedirectedRef.current) {
      hasRedirectedRef.current = true
      if (location.pathname !== '/login') {
        navigate('/login', { replace: true })
      }
    }
  }, [isAuthenticated, allServicesReady, location.pathname, navigate])

  if (isAuthenticated) {
    return <>{children}</>
  }

  if (!allServicesReady) {
    return (
      <ServiceWakeupScreen
        gatewayStatus={readiness.gatewayStatus}
        authStatus={readiness.authStatus}
        resumeStatus={readiness.resumeStatus}
        interviewStatus={readiness.interviewStatus}
        dynamicMessage={readiness.dynamicMessage}
        isTimedOut={readiness.isTimedOut}
        isFailed={readiness.isFailed}
        elapsedSeconds={readiness.elapsedSeconds}
        retryCooldownSeconds={readiness.retryCooldownSeconds}
        onRetry={readiness.retry}
      />
    )
  }

  return <>{children}</>
}

export default function AppRoutes() {
  return (
    <BrowserRouter>
      <ServiceReadinessProvider>
        <AuthProvider>
          <Routes>
          {/* Landing Page Route */}
          <Route path="/" element={<Landing />} />

          {/* Authentication Routes with Service Wakeup Guard */}
          <Route path="/login" element={<ReadinessAuthGuard><PublicRoute><Login /></PublicRoute></ReadinessAuthGuard>} />
          <Route path="/signup" element={<ReadinessAuthGuard><PublicRoute><Signup /></PublicRoute></ReadinessAuthGuard>} />
          <Route path="/verify-otp" element={<ReadinessAuthGuard><PublicRoute><VerifyOtp /></PublicRoute></ReadinessAuthGuard>} />
          <Route path="/forgot-password" element={<ReadinessAuthGuard><PublicRoute><ForgotPassword /></PublicRoute></ReadinessAuthGuard>} />
          <Route path="/reset-password" element={<ReadinessAuthGuard><PublicRoute><ResetPassword /></PublicRoute></ReadinessAuthGuard>} />
          <Route path="/oauth/success" element={<OAuthCallback />} />
          <Route path="/oauth/callback" element={<OAuthCallback />} />

          {/* Information & Legal Routes */}
          <Route path="/privacy-policy" element={<PrivacyPolicy />} />
          <Route path="/terms-and-conditions" element={<TermsAndConditions />} />
          <Route path="/help" element={<HelpCenter />} />
          <Route path="/faq" element={<HelpCenter />} />

          {/* Authenticated Routes */}
          <Route path="/home" element={<ProtectedRoute><Home /></ProtectedRoute>} />
          <Route path="/agent" element={<ProtectedRoute><AIAgent /></ProtectedRoute>} />
          <Route path="/jobs" element={<ProtectedRoute><Jobs /></ProtectedRoute>} />
          <Route path="/profile" element={<ProtectedRoute><Profile /></ProtectedRoute>} />
          <Route path="/settings" element={<ProtectedRoute><Profile /></ProtectedRoute>} />

          {/* Billing & Admin Routes */}
          <Route path="/billing" element={<ProtectedRoute><BillingDashboardPage /></ProtectedRoute>} />
          <Route path="/billing/plans" element={<ProtectedRoute><PlansPricingPage /></ProtectedRoute>} />
          <Route path="/billing/result" element={<ProtectedRoute><PaymentResultPage /></ProtectedRoute>} />
          <Route path="/billing/history" element={<ProtectedRoute><PaymentHistoryPage /></ProtectedRoute>} />
          <Route path="/billing/usage" element={<ProtectedRoute><UsageDashboardPage /></ProtectedRoute>} />
          <Route path="/admin" element={<AdminRoute><AdminOverviewPage /></AdminRoute>} />
          <Route path="/admin/users" element={<AdminRoute><AdminUsersPage /></AdminRoute>} />
          <Route path="/admin/users/:userId" element={<AdminRoute><AdminUserDetailPage /></AdminRoute>} />
          <Route path="/admin/billing" element={<AdminRoute><AdminBillingPage /></AdminRoute>} />
          <Route path="/admin/subscriptions" element={<AdminRoute><AdminSubscriptionsPage /></AdminRoute>} />
          <Route path="/admin/ai-usage" element={<AdminRoute><AdminAiUsagePage /></AdminRoute>} />
          <Route path="/admin/analytics" element={<AdminRoute><AdminAnalyticsPage /></AdminRoute>} />
          <Route path="/admin/services" element={<AdminRoute><AdminServicesHealthPage /></AdminRoute>} />
          <Route path="/admin/audit-logs" element={<AdminRoute><AdminAuditLogsPage /></AdminRoute>} />
          <Route path="/admin/settings" element={<AdminRoute><AdminSettingsPage /></AdminRoute>} />

          {/* Interview Module Routes */}
          <Route path="/interview-preview" element={<CodingInterviewPreviewPage />} />
          <Route path="/interview" element={<ProtectedRoute><InterviewLandingPage /></ProtectedRoute>} />
          <Route path="/interview/setup" element={<ProtectedRoute><InterviewSetupPage /></ProtectedRoute>} />
          <Route path="/interview/:sessionId" element={<ProtectedRoute><InterviewRoomPage /></ProtectedRoute>} />
          <Route path="/interview/:sessionId/report" element={<ProtectedRoute><InterviewReportPage /></ProtectedRoute>} />
          <Route path="/interview/:sessionId/review" element={<ProtectedRoute><InterviewReviewPage /></ProtectedRoute>} />
          <Route path="/interview/:sessionId/transcript" element={<ProtectedRoute><InterviewTranscriptPage /></ProtectedRoute>} />

          {/* Resume Module Routes */}
          <Route
            path="/resume"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeDashboard />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/upload"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeUpload />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/builder"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeBuilder />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/details"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeDetails />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/evaluation"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeEvaluation />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/job-match"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <JobMatch />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />
          <Route
            path="/resume/chat"
            element={
              <ProtectedRoute>
                <ResumeLayout>
                  <ResumeChat />
                </ResumeLayout>
              </ProtectedRoute>
            }
          />

          {/* Fallback Custom 404 Route */}
          <Route path="*" element={<NotFound />} />
        </Routes>
        </AuthProvider>
      </ServiceReadinessProvider>
    </BrowserRouter>
  )
}
