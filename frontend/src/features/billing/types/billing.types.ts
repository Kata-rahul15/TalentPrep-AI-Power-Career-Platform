export type PlanCode = 'FREE' | 'PRO' | 'PRO_PLUS'
export type PaymentProvider = 'RAZORPAY' | 'DUMMY'
export type PaymentMode = 'LIVE' | 'TEST' | 'DUMMY'
export type PaymentStatus = 'CREATED' | 'PENDING' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
export type RefundStatus = 'NONE' | 'REFUND_PENDING' | 'REFUNDED' | 'REFUND_FAILED'
export type SubscriptionSource = 'FREE_DEFAULT' | 'PAID' | 'ADMIN_GRANTED' | 'PROMOTIONAL'
export type SubscriptionStatus = 'ACTIVE' | 'EXPIRED' | 'REVOKED' | 'CANCELLED'
export type FeatureKey = 'RESUME_UPLOAD' | 'INTERVIEW_SESSION'

export interface PlanDto {
  id: string
  planCode: PlanCode
  name: string
  description: string
  amountMinor: number
  currency: string
  billingInterval: string
  durationDays: number
  featureLimits: {
    resumeUploadsPerMonth?: number
    interviewSessionsPerMonth?: number
    aiAgentMessagesPerMonth?: number
    jobMatchesPerMonth?: number
    premiumResumeFeatures?: boolean
    premiumInterviewFeatures?: boolean
    aiAllowanceLabel?: string
    [key: string]: unknown
  }
  active: boolean
}

export interface BillingConfigDto {
  defaultProvider: PaymentProvider
  razorpayEnabled: boolean
  testMode: boolean
  paymentMode: PaymentMode
  razorpayKeyId: string
  dummyProviderEnabled: boolean
  publicTestingNotice: string
}

export interface QuotaStatusItem {
  featureKey: FeatureKey
  limit: number
  reserved: number
  consumed: number
  remaining: number
  periodStart: string
  periodEnd: string
}

export interface BillingOverviewDto {
  userId: string
  planCode: PlanCode
  planName: string
  subscriptionStatus: SubscriptionStatus
  source: SubscriptionSource
  entitlementVersion: number
  currentPeriodStart: string
  currentPeriodEnd: string
  testMode: boolean
  featureLimits: Record<string, unknown>
  quotas: QuotaStatusItem[]
}

export interface PaymentOrderDto {
  paymentOrderId: string
  planCode: PlanCode
  provider: PaymentProvider
  providerOrderId: string
  amountMinor: number
  currency: string
  paymentMode: PaymentMode
  testMode: boolean
  status: PaymentStatus
  checkout: {
    keyId?: string
    providerOrderId?: string
    amountMinor?: number
    currency?: string
    testMode?: boolean
    paymentMode?: string
  }
  createdAt: string
  expiresAt: string
}

export interface PaymentVerificationDto {
  paymentOrderId: string
  transactionId: string | null
  status: PaymentStatus
  paymentMode: PaymentMode
  planCode: PlanCode
  entitlementGranted: boolean
  subscriptionExpiresAt: string | null
  message: string
}

export interface PaymentTransactionDto {
  transactionId: string
  paymentOrderId: string
  userId: string
  provider: PaymentProvider
  providerOrderId: string | null
  providerPaymentId: string | null
  status: PaymentStatus
  refundStatus: RefundStatus
  amountMinor: number
  refundedAmountMinor: number
  currency: string
  paymentMode: PaymentMode
  failureCode: string | null
  failureMessage: string | null
  paidAt: string | null
  createdAt: string
}

export interface AiUsageRecordDto {
  id: string
  usageId: string
  userId: string
  sourceService: string
  featureName: string
  operationName: string
  provider: string
  model: string
  inputTokens: number
  outputTokens: number
  cachedInputTokens: number
  otherTokens?: number
  totalTokens?: number
  callSucceeded: boolean
  inputCost?: number | null
  outputCost?: number | null
  cachedInputCost?: number | null
  otherCost?: number | null
  costAmount: number | null
  costCurrency: string | null
  pricingVersion: string | null
  costStatus: string
  calculationStatus?: string
  usageTimestamp: string
}

export interface FeatureSpendingItem {
  categoryKey: string
  label: string
  requests: number
  inputTokens: number
  outputTokens: number
  estimatedCostUsd: number
  pricedRequests: number
  unpricedRequests: number
}

export interface DailyUsagePoint {
  date: string
  requests: number
  inputTokens: number
  outputTokens: number
  estimatedCostUsd: number
}

export interface UsageSummaryDto {
  periodStart: string
  periodEnd: string
  totalAiRequests: number
  totalInputTokens: number
  totalOutputTokens: number
  estimatedCostUsd?: number
  costCurrency?: string
  usdToInrRate?: number
  pricedRequests?: number
  unpricedRequests?: number
  quotas: QuotaStatusItem[]
  spendingByCategory?: FeatureSpendingItem[]
  dailyTrend?: DailyUsagePoint[]
}

export interface PageResponse<T> {
  content: T[]
  totalElements: number
  totalPages: number
  number: number
  size: number
}

export interface AdminOverviewDto {
  liveRevenueMinor: number
  liveRefundedMinor: number
  netLiveRevenueMinor: number
  testModeVolumeMinor: number
  dummyModeVolumeMinor: number
  succeededPaymentsCount: number
  failedPaymentsCount: number
  failedWebhooksCount: number
  deadLetterOutboxCount: number
  pendingUsageCostCount: number
  failedJobsCount: number
  totalAiCostUsd: number
}

export interface AdminUserRowDto {
  userId: string
  username: string
  email: string
  role: string
  isAccountVerified: boolean
  planCode: string
  activeSubscriptionId?: string
  billing?: BillingOverviewDto
}

export interface AdminUsageCostReportDto {
  totalCostUsd: number
  byService: Array<{
    sourceService: string
    requests: number
    inputTokens: number
    outputTokens: number
    costUsd: number
  }>
  byModel: Array<{
    provider: string
    model: string
    requests: number
    inputTokens: number
    outputTokens: number
    costUsd: number
  }>
}

export interface WebhookEventDto {
  id: string
  provider: PaymentProvider
  providerEventId: string
  eventType: string
  processingStatus: string
  attempts: number
  receivedAt: string
  processedAt: string | null
  lastError: string | null
}

export interface ScheduledJobExecutionDto {
  id: string
  jobName: string
  executionKey: string
  status: string
  lockedBy: string | null
  startedAt: string
  completedAt: string | null
  attempts: number
  processedCount: number
  errorMessage: string | null
}
