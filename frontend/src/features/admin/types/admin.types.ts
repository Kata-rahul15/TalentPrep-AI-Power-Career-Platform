import type {
  AdminOverviewDto,
  AdminUsageCostReportDto,
  AiUsageRecordDto,
  BillingOverviewDto,
  PageResponse,
  PaymentTransactionDto,
  PlanCode,
  SubscriptionSource,
  SubscriptionStatus,
} from '@/features/billing/types/billing.types'

export type AccountStatus = 'ACTIVE' | 'BLOCKED' | 'SUSPENDED' | 'DELETED'
export type UserStatusAction =
  | 'BLOCK'
  | 'UNBLOCK'
  | 'SUSPEND'
  | 'REACTIVATE'
  | 'REVOKE_SESSIONS'
  | 'RESTORE'

export interface TrendPoint {
  date: string
  count: number
}

export interface AdminAuthOverviewDto {
  totalUsers: number
  activeUsers: number
  blockedUsers: number
  suspendedUsers: number
  deletedUsers: number
  verifiedUsers: number
  newUsersToday: number
  newUsersThisWeek: number
  newUsersThisMonth: number
  adminCount: number
  userCount: number
  freeUsers: number
  proUsers: number
  proPlusUsers: number
  planDistribution: Record<string, number>
  registrationTrend: TrendPoint[]
  registrationEnabled: boolean
}

export interface AdminCombinedOverviewDto extends AdminOverviewDto {
  totalAiRequests?: number
  totalInputTokens?: number
  totalOutputTokens?: number
  totalAiTokens?: number
  activeSubscriptionsCount?: number
  expiredSubscriptionsCount?: number
  cancelledSubscriptionsCount?: number
  revokedSubscriptionsCount?: number
  authStats?: Partial<AdminAuthOverviewDto>
}

export interface AdminUserDto {
  userId: string
  username: string
  email: string
  role: string
  roles: string[]
  status: AccountStatus
  statusReason?: string | null
  statusUpdatedAt?: string | null
  isAccountVerified: boolean
  provider: string
  planCode: PlanCode | string
  entitlementExpiresAt?: string | null
  lastLoginAt?: string | null
  deletedAt?: string | null
  createdAt: string
  updatedAt?: string | null
}

export interface AuthAdminAuditLogDto {
  id: number
  adminUserId: string
  adminEmail: string
  targetUserId?: string | null
  targetEmail?: string | null
  action: string
  reason: string
  result: string
  metadata?: string | null
  createdAt: string
}

export interface BillingAdminAuditLogDto {
  id: string
  adminUserId: string
  adminEmail?: string | null
  targetUserId?: string | null
  action: string
  reason: string
  metadata?: string | null
  createdAt: string
}

export interface AdminSubscriptionDto {
  id: string
  userId: string
  planId: string
  planCode: PlanCode
  source: SubscriptionSource
  status: SubscriptionStatus
  paymentOrderId?: string | null
  entitlementVersion: number
  grantedByAdminId?: string | null
  grantReason?: string | null
  currentPeriodStart: string
  currentPeriodEnd: string
  cancelledAt?: string | null
  revokedAt?: string | null
  createdAt: string
}

export interface AdminUserBillingDetailDto {
  authProfile?: AdminUserDto | null
  overview: BillingOverviewDto
  subscriptions: AdminSubscriptionDto[]
  transactions: PaymentTransactionDto[]
  aiUsageSummary?: {
    requests: number
    inputTokens: number
    outputTokens: number
    totalTokens: number
    costUsd: number
  }
  recentAiUsage?: AiUsageRecordDto[]
  resumeSummary?: {
    available?: boolean
    resumeCount?: number
    activeResumeStatus?: string | null
    latestAtsScore?: number | null
    jobMatchCount?: number
    agentMessageCount?: number
  }
  interviewSummary?: {
    available?: boolean
    totalSessions?: number
    completedSessions?: number
    averageScore?: number | null
    lastSessionAt?: string | null
  }
  auditLogs?: BillingAdminAuditLogDto[]
}

export interface ExtendedUsageCostReportDto extends AdminUsageCostReportDto {
  totalRequests?: number
  totalInputTokens?: number
  totalOutputTokens?: number
  totalTokens?: number
  byFeature?: Array<{
    featureName: string
    requests: number
    inputTokens: number
    outputTokens: number
    costUsd: number
  }>
  topUsers?: Array<{
    userId: string
    requests: number
    inputTokens: number
    outputTokens: number
    costUsd: number
  }>
  usersExceedingQuota?: Array<{
    userId: string
    featureKey: string
    planCode: string
    limitCount: number
    reservedCount: number
    consumedCount: number
    periodEnd: string
  }>
  dailyTrend?: Array<{
    date: string
    requests: number
    tokens: number
    costUsd: number
  }>
}

export interface AdminAnalyticsDto {
  from: string
  to: string
  range: string
  revenueTrend: Array<{
    date: string
    liveRevenueMinor: number
    testVolumeMinor: number
  }>
  paymentSuccessRate: number
  succeededPayments: number
  failedPayments: number
  conversionRate: number
  planDistribution: Record<string, number>
  aiTrend: Array<{
    date: string
    requests: number
    tokens: number
    costUsd: number
  }>
  authStats: Partial<AdminAuthOverviewDto>
  resumeActivity?: {
    available?: boolean
    totalResumes?: number
    readyResumes?: number
    failedResumes?: number
    totalEvaluations?: number
    totalJobMatches?: number
    totalAgentMessages?: number
    resumesInWindow?: number
    dailyTrend?: TrendPoint[]
  }
  interviewActivity?: {
    available?: boolean
    totalSessions?: number
    completedSessions?: number
    inProgressSessions?: number
    cancelledSessions?: number
    failedSessions?: number
    totalReports?: number
    averageOverallScore?: number | null
    sessionsInWindow?: number
    dailyTrend?: TrendPoint[]
  }
}

export interface ServiceHealthItemDto {
  service: string
  status: 'UP' | 'DOWN' | string
  latencyMs: number
  lastCheckedAt: string
  error?: string | null
}

export interface PlatformHealthResponseDto {
  checkedAt: string
  redisUp: boolean
  healthyCount: number
  totalCount: number
  services: ServiceHealthItemDto[]
}

export interface PlatformSettingsDto {
  registrationEnabled: string
  maintenanceMode: string
  aiMonthlyCostAlertUsd: string
  checkoutEnabled: string
  [key: string]: string
}

export type AdminUserDetailCombinedDto = AdminUserDto & {
  auditLogs?: AuthAdminAuditLogDto[]
}

export type { PageResponse }
