import axios from 'axios'
import { API } from '@/core/config/api'

export type BackendWakeupState = 'NOT_STARTED' | 'WAKING' | 'READY' | 'UNAVAILABLE'

export interface BackendServiceStatusDto {
  state: BackendWakeupState
  attempts: number
  startedAt?: string | null
  lastCheckedAt?: string | null
  readyAt?: string | null
  error?: string | null
}

export interface ServiceWakeupStatusPayload {
  status: string
  ready: boolean
  allReady: boolean
  monitoringActive: boolean
  maxMonitoringSeconds: number
  gatewayService?: string
  authService?: string
  resumeService?: string
  interviewService?: string
  services?: {
    gateway?: BackendServiceStatusDto
    auth?: BackendServiceStatusDto
    resume?: BackendServiceStatusDto
    interview?: BackendServiceStatusDto
  }
}

export interface ServiceReadinessResponse {
  gatewayReachable: boolean
  status: string
  ready: boolean
  allReady: boolean
  monitoringActive: boolean
  maxMonitoringSeconds: number
  gatewayState: BackendWakeupState
  authState: BackendWakeupState
  resumeState: BackendWakeupState
  interviewState: BackendWakeupState
  gatewayService: string
  authService: string
  resumeService: string
  interviewService: string
  rawServices?: ServiceWakeupStatusPayload['services']
}

const REQUEST_TIMEOUT_MS = 8000

function normalizeState(
  dtoState: unknown,
  legacyLabel: unknown,
  fallback: BackendWakeupState
): BackendWakeupState {
  if (
    dtoState === 'NOT_STARTED' ||
    dtoState === 'WAKING' ||
    dtoState === 'READY' ||
    dtoState === 'UNAVAILABLE'
  ) {
    return dtoState
  }
  if (legacyLabel === 'UP') return 'READY'
  if (legacyLabel === 'UNAVAILABLE') return 'UNAVAILABLE'
  if (legacyLabel === 'STARTING') return 'WAKING'
  return fallback
}

function mapGatewayPayload(data: Partial<ServiceWakeupStatusPayload> | undefined): ServiceReadinessResponse {
  const gatewayState = normalizeState(data?.services?.gateway?.state, data?.gatewayService ?? 'UP', 'READY')
  const authState = normalizeState(data?.services?.auth?.state, data?.authService, 'WAKING')
  const resumeState = normalizeState(data?.services?.resume?.state, data?.resumeService, 'WAKING')
  const interviewState = normalizeState(data?.services?.interview?.state, data?.interviewService, 'WAKING')

  const allReady =
    Boolean(data?.allReady ?? data?.ready) &&
    gatewayState === 'READY' &&
    authState === 'READY' &&
    resumeState === 'READY' &&
    interviewState === 'READY'

  return {
    gatewayReachable: true,
    status: data?.status || (allReady ? 'READY' : 'STARTING'),
    ready: allReady,
    allReady,
    monitoringActive: Boolean(data?.monitoringActive),
    maxMonitoringSeconds:
      typeof data?.maxMonitoringSeconds === 'number' && data.maxMonitoringSeconds > 0
        ? data.maxMonitoringSeconds
        : 540,
    gatewayState,
    authState,
    resumeState,
    interviewState,
    gatewayService: data?.gatewayService || (gatewayState === 'READY' ? 'UP' : 'STARTING'),
    authService: data?.authService || (authState === 'READY' ? 'UP' : authState === 'UNAVAILABLE' ? 'UNAVAILABLE' : 'STARTING'),
    resumeService: data?.resumeService || (resumeState === 'READY' ? 'UP' : resumeState === 'UNAVAILABLE' ? 'UNAVAILABLE' : 'STARTING'),
    interviewService:
      data?.interviewService ||
      (interviewState === 'READY' ? 'UP' : interviewState === 'UNAVAILABLE' ? 'UNAVAILABLE' : 'STARTING'),
    rawServices: data?.services,
  }
}

function gatewayColdStartFallback(): ServiceReadinessResponse {
  return {
    gatewayReachable: false,
    status: 'STARTING',
    ready: false,
    allReady: false,
    monitoringActive: true,
    maxMonitoringSeconds: 540,
    gatewayState: 'WAKING',
    authState: 'NOT_STARTED',
    resumeState: 'NOT_STARTED',
    interviewState: 'NOT_STARTED',
    gatewayService: 'STARTING',
    authService: 'STARTING',
    resumeService: 'STARTING',
    interviewService: 'STARTING',
  }
}

/**
 * Initiates or joins the Gateway-coordinated wake-up cycle via POST /api/system/wakeup.
 */
export const triggerServiceWakeup = async (
  signal?: AbortSignal
): Promise<ServiceReadinessResponse> => {
  const gatewayUrl = API.BASE_URL.replace(/\/+$/, '')
  const wakeupUrl = `${gatewayUrl}/api/system/wakeup`

  try {
    const response = await axios.post<ServiceWakeupStatusPayload>(
      wakeupUrl,
      {},
      {
        signal,
        timeout: REQUEST_TIMEOUT_MS,
        withCredentials: true,
      }
    )

    if (response.data && typeof response.data === 'object') {
      return mapGatewayPayload(response.data)
    }

    return gatewayColdStartFallback()
  } catch (err: unknown) {
    if (axios.isCancel(err)) {
      throw err
    }
    return gatewayColdStartFallback()
  }
}

/**
 * Reads the current readiness snapshot from Gateway GET /api/system/wakeup/status.
 * Never initiates new checks on its own and never uses /health as a false-ready shortcut.
 */
export const fetchServiceWakeupStatus = async (
  signal?: AbortSignal,
  pollAttempt: number = 1
): Promise<ServiceReadinessResponse> => {
  const gatewayUrl = API.BASE_URL.replace(/\/+$/, '')
  const statusUrl = `${gatewayUrl}/api/system/wakeup/status`

  console.log(`[ServiceReadiness] Poll attempt number: ${pollAttempt}`)

  try {
    const response = await axios.get<ServiceWakeupStatusPayload>(statusUrl, {
      signal,
      timeout: REQUEST_TIMEOUT_MS,
      withCredentials: true,
    })

    if (response.data && typeof response.data === 'object') {
      return mapGatewayPayload(response.data)
    }

    return gatewayColdStartFallback()
  } catch (err: unknown) {
    if (axios.isCancel(err)) {
      throw err
    }
    return gatewayColdStartFallback()
  }
}

/**
 * Backward-compatible alias that polls Gateway readiness status.
 */
export const checkServiceReadiness = fetchServiceWakeupStatus
