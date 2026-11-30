import { useEffect } from 'react'
import {
  useServiceReadinessContext,
  isReadinessVerified,
  setReadinessVerified,
  invalidateReadiness,
  type ServiceConnectionStatus,
  type ServiceReadinessContextValue,
} from '@/core/health/serviceReadinessState'

export type { ServiceConnectionStatus }
export { isReadinessVerified, setReadinessVerified, invalidateReadiness }

export type UseServiceReadinessReturn = ServiceReadinessContextValue

export function useServiceReadiness(autoStart = false): UseServiceReadinessReturn {
  const ctx = useServiceReadinessContext()
  const { checkReadiness, isReady, isTimedOut, isFailed, isChecking } = ctx

  useEffect(() => {
    if (
      autoStart &&
      !isReadinessVerified() &&
      !isReady &&
      !isTimedOut &&
      !isFailed &&
      !isChecking
    ) {
      checkReadiness()
    }
  }, [autoStart, checkReadiness, isReady, isTimedOut, isFailed, isChecking])

  return ctx
}
