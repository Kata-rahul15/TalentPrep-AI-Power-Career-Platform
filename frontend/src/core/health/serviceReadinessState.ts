import { createContext, useContext } from 'react'

export type ServiceConnectionStatus =
  | 'connecting'
  | 'waking'
  | 'ready'
  | 'connected'
  | 'unavailable'

export interface ServiceReadinessContextValue {
  isChecking: boolean
  isReady: boolean
  isTimedOut: boolean
  isFailed: boolean
  hasUnavailableService: boolean
  errorMessage: string | null
  elapsedSeconds: number
  retryCooldownSeconds: number
  gatewayStatus: ServiceConnectionStatus
  authStatus: ServiceConnectionStatus
  resumeStatus: ServiceConnectionStatus
  interviewStatus: ServiceConnectionStatus
  dynamicMessage: string
  checkReadiness: (options?: { force?: boolean }) => void
  retry: () => void
}

export const ServiceReadinessContext = createContext<ServiceReadinessContextValue | undefined>(undefined)

// In-memory readiness verification flag for the current page session.
// Once pre-login wake-up completes, it remains verified without expiring mid-session.
let globalReadinessVerified = false

export const isReadinessVerified = (): boolean => {
  return globalReadinessVerified
}

export const setReadinessVerified = (verified: boolean) => {
  globalReadinessVerified = verified
}

export const invalidateReadiness = () => {
  globalReadinessVerified = false
}

export function useServiceReadinessContext(): ServiceReadinessContextValue {
  const ctx = useContext(ServiceReadinessContext)
  if (!ctx) {
    throw new Error('useServiceReadinessContext must be used within a ServiceReadinessProvider')
  }
  return ctx
}

export function useServiceReadinessOptional(): ServiceReadinessContextValue | undefined {
  return useContext(ServiceReadinessContext)
}
