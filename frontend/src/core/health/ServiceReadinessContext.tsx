import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react'
import {
  triggerServiceWakeup,
  fetchServiceWakeupStatus,
  type BackendWakeupState,
  type ServiceReadinessResponse,
} from '@/core/health/healthService'
import { API } from '@/core/config/api'
import {
  ServiceReadinessContext,
  isReadinessVerified,
  setReadinessVerified,
  invalidateReadiness,
  type ServiceConnectionStatus,
  type ServiceReadinessContextValue,
} from '@/core/health/serviceReadinessState'

const POLL_FAST_INTERVAL_MS = 3000
const POLL_STEADY_INTERVAL_MS = 5000
const STEADY_THRESHOLD_MS = 60_000
const GATEWAY_COLD_START_TIMEOUT_MS = 120_000
const DEFAULT_MAX_CLIENT_MONITORING_MS = 570_000
const RETRY_COOLDOWN_MS = 5000

function mapBackendStateToUi(state: BackendWakeupState): ServiceConnectionStatus {
  switch (state) {
    case 'READY':
      return 'ready'
    case 'UNAVAILABLE':
      return 'unavailable'
    case 'WAKING':
    case 'NOT_STARTED':
    default:
      return 'waking'
  }
}

export function ServiceReadinessProvider({ children }: { children: React.ReactNode }) {
  const initiallyVerified = isReadinessVerified()

  const [isChecking, setIsChecking] = useState<boolean>(false)
  const [isReady, setIsReady] = useState<boolean>(initiallyVerified)
  const [isTimedOut, setIsTimedOut] = useState<boolean>(false)
  const [isFailed, setIsFailed] = useState<boolean>(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const [elapsedSeconds, setElapsedSeconds] = useState<number>(0)
  const [retryCooldownSeconds, setRetryCooldownSeconds] = useState<number>(0)

  const [gatewayStatus, setGatewayStatus] = useState<ServiceConnectionStatus>(
    initiallyVerified ? 'connected' : 'connecting'
  )
  const [authStatus, setAuthStatus] = useState<ServiceConnectionStatus>(
    initiallyVerified ? 'ready' : 'waking'
  )
  const [resumeStatus, setResumeStatus] = useState<ServiceConnectionStatus>(
    initiallyVerified ? 'ready' : 'waking'
  )
  const [interviewStatus, setInterviewStatus] = useState<ServiceConnectionStatus>(
    initiallyVerified ? 'ready' : 'waking'
  )

  const pollingTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null)
  const elapsedTimerRef = useRef<ReturnType<typeof setInterval> | null>(null)
  const cooldownTimerRef = useRef<ReturnType<typeof setInterval> | null>(null)
  const abortControllerRef = useRef<AbortController | null>(null)
  const inFlightRef = useRef<boolean>(false)
  const isCheckingRef = useRef<boolean>(false)
  const needsWakeupPostRef = useRef<boolean>(true)
  const startTimeRef = useRef<number>(0)
  const gatewayUnreachableSinceRef = useRef<number | null>(null)
  const maxClientMonitoringMsRef = useRef<number>(DEFAULT_MAX_CLIENT_MONITORING_MS)
  const pollAttemptRef = useRef<number>(0)
  const lastRetryAtRef = useRef<number>(0)
  const executePollStepRef = useRef<() => Promise<void>>(async () => {})

  const clearTimers = useCallback(() => {
    if (pollingTimerRef.current) {
      clearTimeout(pollingTimerRef.current)
      pollingTimerRef.current = null
    }
    if (elapsedTimerRef.current) {
      clearInterval(elapsedTimerRef.current)
      elapsedTimerRef.current = null
    }
  }, [])

  const abortPendingRequest = useCallback(() => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort()
      abortControllerRef.current = null
    }
    inFlightRef.current = false
  }, [])

  useEffect(() => {
    return () => {
      clearTimers()
      if (cooldownTimerRef.current) {
        clearInterval(cooldownTimerRef.current)
        cooldownTimerRef.current = null
      }
      abortPendingRequest()
    }
  }, [clearTimers, abortPendingRequest])

  const stopMonitoringWithFailure = useCallback(
    (message: string, markGatewayUnavailable: boolean) => {
      clearTimers()
      isCheckingRef.current = false
      setIsChecking(false)
      setIsTimedOut(true)
      setIsFailed(true)
      setErrorMessage(message)
      if (markGatewayUnavailable) {
        setGatewayStatus('unavailable')
      }
    },
    [clearTimers]
  )

  const executePollStep = useCallback(async () => {
    if (inFlightRef.current) return
    inFlightRef.current = true
    pollAttemptRef.current += 1

    const totalElapsedMs = Date.now() - startTimeRef.current
    if (totalElapsedMs >= maxClientMonitoringMsRef.current) {
      stopMonitoringWithFailure('Services are taking longer than expected.', false)
      inFlightRef.current = false
      return
    }

    const controller = new AbortController()
    abortControllerRef.current = controller

    try {
      const data: ServiceReadinessResponse = needsWakeupPostRef.current
        ? await triggerServiceWakeup(controller.signal)
        : await fetchServiceWakeupStatus(controller.signal, pollAttemptRef.current)

      inFlightRef.current = false

      if (!data.gatewayReachable) {
        setGatewayStatus('connecting')
        needsWakeupPostRef.current = true

        if (gatewayUnreachableSinceRef.current === null) {
          gatewayUnreachableSinceRef.current = Date.now()
        }
        const unreachableDuration = Date.now() - gatewayUnreachableSinceRef.current
        if (unreachableDuration >= GATEWAY_COLD_START_TIMEOUT_MS) {
          stopMonitoringWithFailure(
            'API Gateway is taking longer than expected to respond.',
            true
          )
          return
        }

        pollingTimerRef.current = setTimeout(() => {
          void executePollStepRef.current()
        }, POLL_FAST_INTERVAL_MS)
        return
      }

      // Gateway responded cleanly
      gatewayUnreachableSinceRef.current = null
      setGatewayStatus('connected')
      maxClientMonitoringMsRef.current = (data.maxMonitoringSeconds + 60) * 1000

      // Re-trigger POST /api/system/wakeup if Gateway restarted mid-cycle (NOT_STARTED)
      const anyNotStarted =
        data.authState === 'NOT_STARTED' ||
        data.resumeState === 'NOT_STARTED' ||
        data.interviewState === 'NOT_STARTED'
      needsWakeupPostRef.current = anyNotStarted

      const nextAuth = mapBackendStateToUi(data.authState)
      const nextResume = mapBackendStateToUi(data.resumeState)
      const nextInterview = mapBackendStateToUi(data.interviewState)

      // Update each service independently without resetting already-READY services
      setAuthStatus((prev) => (prev === 'ready' ? 'ready' : nextAuth))
      setResumeStatus((prev) => (prev === 'ready' ? 'ready' : nextResume))
      setInterviewStatus((prev) => (prev === 'ready' ? 'ready' : nextInterview))

      if (data.allReady) {
        console.log('[ServiceReadiness] All four services reported READY.')
        setReadinessVerified(true)
        setIsReady(true)
        setIsChecking(false)
        setIsTimedOut(false)
        setIsFailed(false)
        setErrorMessage(null)
        isCheckingRef.current = false
        clearTimers()
        return
      }

      const anyWaking =
        data.authState === 'WAKING' ||
        data.resumeState === 'WAKING' ||
        data.interviewState === 'WAKING'

      if (!data.monitoringActive && !anyWaking && !anyNotStarted) {
        stopMonitoringWithFailure(
          'One or more services took longer than expected to start.',
          false
        )
        return
      }

      const nextDelay =
        Date.now() - startTimeRef.current >= STEADY_THRESHOLD_MS && !anyNotStarted
          ? POLL_STEADY_INTERVAL_MS
          : POLL_FAST_INTERVAL_MS

      pollingTimerRef.current = setTimeout(() => {
        void executePollStepRef.current()
      }, nextDelay)
    } catch (err: unknown) {
      inFlightRef.current = false
      const errorObj = err as { name?: string; message?: string }
      if (errorObj?.name === 'CanceledError' || errorObj?.message?.includes('canceled')) {
        return
      }

      pollingTimerRef.current = setTimeout(() => {
        void executePollStepRef.current()
      }, POLL_FAST_INTERVAL_MS)
    }
  }, [clearTimers, stopMonitoringWithFailure])

  useEffect(() => {
    executePollStepRef.current = executePollStep
  }, [executePollStep])

  const checkReadiness = useCallback(
    (options?: { force?: boolean }) => {
      const force = Boolean(options?.force)

      if (isReadinessVerified() && !force) {
        setIsReady(true)
        setIsChecking(false)
        isCheckingRef.current = false
        setGatewayStatus('connected')
        setAuthStatus('ready')
        setResumeStatus('ready')
        setInterviewStatus('ready')
        return
      }

      // Prevent duplicate concurrent polling loops
      if (isCheckingRef.current && !force) {
        return
      }

      console.log('[ServiceReadiness] Starting Gateway-coordinated wake-up:', API.BASE_URL)
      clearTimers()
      if (force) {
        abortPendingRequest()
      }

      pollAttemptRef.current = 0
      needsWakeupPostRef.current = true
      gatewayUnreachableSinceRef.current = null
      isCheckingRef.current = true

      setIsChecking(true)
      setIsReady(false)
      setIsTimedOut(false)
      setIsFailed(false)
      setErrorMessage(null)
      setElapsedSeconds(0)

      // Preserve any services already confirmed ready
      setGatewayStatus((prev) => (prev === 'connected' ? 'connected' : 'connecting'))
      setAuthStatus((prev) => (prev === 'ready' ? 'ready' : 'waking'))
      setResumeStatus((prev) => (prev === 'ready' ? 'ready' : 'waking'))
      setInterviewStatus((prev) => (prev === 'ready' ? 'ready' : 'waking'))

      startTimeRef.current = Date.now()
      elapsedTimerRef.current = setInterval(() => {
        const seconds = Math.floor((Date.now() - startTimeRef.current) / 1000)
        setElapsedSeconds(seconds)
      }, 1000)

      void executePollStep()
    },
    [clearTimers, abortPendingRequest, executePollStep]
  )

  const retry = useCallback(() => {
    const now = Date.now()
    const sinceLast = now - lastRetryAtRef.current
    if (sinceLast < RETRY_COOLDOWN_MS || isCheckingRef.current) {
      return
    }

    lastRetryAtRef.current = now
    setRetryCooldownSeconds(Math.ceil(RETRY_COOLDOWN_MS / 1000))
    if (cooldownTimerRef.current) {
      clearInterval(cooldownTimerRef.current)
    }
    cooldownTimerRef.current = setInterval(() => {
      const remaining = Math.ceil((RETRY_COOLDOWN_MS - (Date.now() - lastRetryAtRef.current)) / 1000)
      if (remaining <= 0) {
        setRetryCooldownSeconds(0)
        if (cooldownTimerRef.current) {
          clearInterval(cooldownTimerRef.current)
          cooldownTimerRef.current = null
        }
      } else {
        setRetryCooldownSeconds(remaining)
      }
    }, 500)

    console.log('[ServiceReadiness] Manual retry triggered.')
    invalidateReadiness()
    checkReadiness({ force: true })
  }, [checkReadiness])

  const hasUnavailableService =
    gatewayStatus === 'unavailable' ||
    authStatus === 'unavailable' ||
    resumeStatus === 'unavailable' ||
    interviewStatus === 'unavailable'

  const dynamicMessage = useMemo(() => {
    if (isReady) {
      return 'All services are ready. Redirecting to login...'
    }
    if (isTimedOut || isFailed || hasUnavailableService) {
      return errorMessage || 'Some services are taking longer than expected.'
    }
    if (gatewayStatus === 'connecting') {
      return 'Connecting to API Gateway...'
    }
    if (elapsedSeconds > 60) {
      return 'AI services are still warming up. Cold starts can take a few minutes.'
    }
    if (elapsedSeconds > 15) {
      return 'Waking backend microservices...'
    }
    return 'Starting workspace services...'
  }, [isReady, isTimedOut, isFailed, hasUnavailableService, errorMessage, gatewayStatus, elapsedSeconds])

  const value = useMemo<ServiceReadinessContextValue>(
    () => ({
      isChecking,
      isReady,
      isTimedOut,
      isFailed,
      hasUnavailableService,
      errorMessage,
      elapsedSeconds,
      retryCooldownSeconds,
      gatewayStatus,
      authStatus,
      resumeStatus,
      interviewStatus,
      dynamicMessage,
      checkReadiness,
      retry,
    }),
    [
      isChecking,
      isReady,
      isTimedOut,
      isFailed,
      hasUnavailableService,
      errorMessage,
      elapsedSeconds,
      retryCooldownSeconds,
      gatewayStatus,
      authStatus,
      resumeStatus,
      interviewStatus,
      dynamicMessage,
      checkReadiness,
      retry,
    ]
  )

  return (
    <ServiceReadinessContext.Provider value={value}>
      {children}
    </ServiceReadinessContext.Provider>
  )
}
