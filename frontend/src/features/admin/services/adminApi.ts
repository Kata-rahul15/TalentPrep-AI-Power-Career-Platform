import { api } from '@/core/api/apiClient'
import { billingApi } from '@/features/billing/services/billingApi'
import type {
  PaymentMode,
  PaymentStatus,
  PaymentTransactionDto,
  PlanCode,
  SubscriptionSource,
  SubscriptionStatus,
} from '@/features/billing/types/billing.types'
import type {
  AdminAnalyticsDto,
  AdminAuthOverviewDto,
  AdminCombinedOverviewDto,
  AdminSubscriptionDto,
  AdminUserBillingDetailDto,
  AdminUserDetailCombinedDto,
  AdminUserDto,
  AuthAdminAuditLogDto,
  BillingAdminAuditLogDto,
  ExtendedUsageCostReportDto,
  PageResponse,
  PlatformHealthResponseDto,
  PlatformSettingsDto,
  UserStatusAction,
} from '../types/admin.types'

export const adminApi = {
  // Reuse existing billing endpoints
  billing: billingApi,

  // Auth Admin APIs (via API Gateway -> Authentication-Service)
  async getAuthOverview(days = 30): Promise<AdminAuthOverviewDto> {
    const { data } = await api.get<AdminAuthOverviewDto>('/api/auth/admin/overview', {
      params: { days },
    })
    return data
  },

  async listUsers(params: {
    query?: string
    role?: string
    status?: string
    planCode?: string
    from?: string
    to?: string
    sortBy?: string
    sortDir?: string
    page?: number
    size?: number
  }): Promise<PageResponse<AdminUserDto>> {
    const cleanParams: Record<string, unknown> = {}
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        cleanParams[k] = v
      }
    })
    const { data } = await api.get<PageResponse<AdminUserDto>>('/api/auth/admin/users', {
      params: cleanParams,
    })
    return data
  },

  async getAuthUserDetail(userId: string): Promise<AdminUserDetailCombinedDto> {
    const { data } = await api.get<AdminUserDetailCombinedDto>(`/api/auth/admin/users/${userId}`)
    return data
  },

  async updateUserStatus(
    userId: string,
    action: UserStatusAction,
    reason: string
  ): Promise<AdminUserDto> {
    const { data } = await api.patch<AdminUserDto>(`/api/auth/admin/users/${userId}/status`, {
      action,
      reason,
    })
    return data
  },

  async updateUserRole(
    userId: string,
    role: 'ROLE_USER' | 'ROLE_ADMIN',
    reason: string
  ): Promise<AdminUserDto> {
    const { data } = await api.patch<AdminUserDto>(`/api/auth/admin/users/${userId}/roles`, {
      role,
      reason,
    })
    return data
  },

  async deleteUser(userId: string, reason: string): Promise<AdminUserDto> {
    const { data } = await api.delete<AdminUserDto>(`/api/auth/admin/users/${userId}`, {
      params: { reason },
    })
    return data
  },

  async getAuthAuditLogs(params: {
    query?: string
    action?: string
    targetUserId?: string
    page?: number
    size?: number
  }): Promise<PageResponse<AuthAdminAuditLogDto>> {
    const { data } = await api.get<PageResponse<AuthAdminAuditLogDto>>('/api/auth/admin/audit-logs', {
      params,
    })
    return data
  },

  // Payment & Platform Admin APIs (via API Gateway -> Payment-Service)
  async getBillingOverview(): Promise<AdminCombinedOverviewDto> {
    const data = await billingApi.getAdminOverview()
    return data as AdminCombinedOverviewDto
  },

  async getUserBillingDetail(userId: string): Promise<AdminUserBillingDetailDto> {
    const { data } = await api.get<AdminUserBillingDetailDto>(`/api/admin/billing/users/${userId}`)
    return data
  },

  async listSubscriptions(params: {
    status?: SubscriptionStatus
    planCode?: PlanCode
    source?: SubscriptionSource
    userId?: string
    page?: number
    size?: number
  }): Promise<PageResponse<AdminSubscriptionDto>> {
    const cleanParams: Record<string, unknown> = {}
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        cleanParams[k] = v
      }
    })
    const { data } = await api.get<PageResponse<AdminSubscriptionDto>>('/api/admin/billing/subscriptions', {
      params: cleanParams,
    })
    return data
  },

  async listTransactions(params: {
    mode?: PaymentMode
    status?: PaymentStatus
    query?: string
    page?: number
    size?: number
  }): Promise<PageResponse<PaymentTransactionDto>> {
    const cleanParams: Record<string, unknown> = {}
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        cleanParams[k] = v
      }
    })
    const { data } = await api.get<PageResponse<PaymentTransactionDto>>('/api/admin/billing/transactions', {
      params: cleanParams,
    })
    return data
  },

  async exportTransactionsCsv(params: {
    mode?: PaymentMode
    status?: PaymentStatus
    query?: string
  }): Promise<string> {
    const cleanParams: Record<string, unknown> = {}
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        cleanParams[k] = v
      }
    })
    const { data } = await api.get<string>('/api/admin/billing/transactions/export', {
      params: cleanParams,
      responseType: 'text',
    })
    return data
  },

  async getUsageReport(): Promise<ExtendedUsageCostReportDto> {
    const data = await billingApi.getAdminUsageReport()
    return data as ExtendedUsageCostReportDto
  },

  async getAnalytics(params: {
    range?: string
    from?: string
    to?: string
  }): Promise<AdminAnalyticsDto> {
    const cleanParams: Record<string, unknown> = {}
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        cleanParams[k] = v
      }
    })
    const { data } = await api.get<AdminAnalyticsDto>('/api/admin/billing/analytics', {
      params: cleanParams,
    })
    return data
  },

  async getBillingAuditLogs(params: {
    query?: string
    action?: string
    targetUserId?: string
    page?: number
    size?: number
  }): Promise<PageResponse<BillingAdminAuditLogDto>> {
    const { data } = await api.get<PageResponse<BillingAdminAuditLogDto>>('/api/admin/billing/audit-logs', {
      params,
    })
    return data
  },

  async getSettings(): Promise<PlatformSettingsDto> {
    const { data } = await api.get<PlatformSettingsDto>('/api/admin/billing/settings')
    return data
  },

  async updateSettings(updates: Partial<PlatformSettingsDto>): Promise<PlatformSettingsDto> {
    const { data } = await api.put<PlatformSettingsDto>('/api/admin/billing/settings', updates)
    return data
  },

  // Gateway Service Health API
  async getServicesHealth(): Promise<PlatformHealthResponseDto> {
    const { data } = await api.get<PlatformHealthResponseDto>('/api/admin/services/health')
    return data
  },
}
