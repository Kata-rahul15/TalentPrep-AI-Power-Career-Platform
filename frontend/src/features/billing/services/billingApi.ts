import { api } from '@/core/api/apiClient'
import type {
  AdminOverviewDto,
  AdminUsageCostReportDto,
  AdminUserRowDto,
  AiUsageRecordDto,
  BillingConfigDto,
  BillingOverviewDto,
  PageResponse,
  PaymentMode,
  PaymentOrderDto,
  PaymentProvider,
  PaymentStatus,
  PaymentTransactionDto,
  PaymentVerificationDto,
  PlanCode,
  PlanDto,
  ScheduledJobExecutionDto,
  SubscriptionSource,
  UsageSummaryDto,
  WebhookEventDto,
} from '../types/billing.types'

export function formatMinorCurrency(amountMinor: number, currency = 'INR'): string {
  const major = amountMinor / 100
  try {
    return new Intl.NumberFormat('en-IN', {
      style: 'currency',
      currency,
      maximumFractionDigits: major % 1 === 0 ? 0 : 2,
    }).format(major)
  } catch {
    return `${currency} ${major.toFixed(2)}`
  }
}

export const billingApi = {
  async getPlans(): Promise<PlanDto[]> {
    const { data } = await api.get<{ plans: PlanDto[] }>('/api/payments/plans')
    return data.plans ?? []
  },

  async getConfig(): Promise<BillingConfigDto> {
    const { data } = await api.get<BillingConfigDto>('/api/payments/config')
    return data
  },

  async getOverview(): Promise<BillingOverviewDto> {
    const { data } = await api.get<BillingOverviewDto>('/api/payments/billing')
    return data
  },

  async createOrder(
    planCode: PlanCode,
    idempotencyKey: string,
    provider?: PaymentProvider
  ): Promise<PaymentOrderDto> {
    const { data } = await api.post<PaymentOrderDto>(
      '/api/payments/orders',
      { planCode, provider },
      { headers: { 'Idempotency-Key': idempotencyKey } }
    )
    return data
  },

  async verifyPayment(payload: {
    paymentOrderId: string
    provider: PaymentProvider
    providerOrderId: string
    providerPaymentId: string
    signature: string
  }): Promise<PaymentVerificationDto> {
    const { data } = await api.post<PaymentVerificationDto>('/api/payments/verify', payload)
    return data
  },

  async getOrder(paymentOrderId: string): Promise<PaymentOrderDto> {
    const { data } = await api.get<PaymentOrderDto>(`/api/payments/${paymentOrderId}`)
    return data
  },

  async cancelOrder(paymentOrderId: string, reason?: string): Promise<PaymentOrderDto> {
    const { data } = await api.post<PaymentOrderDto>(`/api/payments/${paymentOrderId}/cancel`, {
      ...(reason ? { reason } : {}),
    })
    return data
  },

  async reconcileOrder(paymentOrderId: string): Promise<PaymentOrderDto> {
    const { data } = await api.post<PaymentOrderDto>(`/api/payments/${paymentOrderId}/reconcile`, {})
    return data
  },

  async getHistory(page = 0, size = 15, status?: PaymentStatus): Promise<PageResponse<PaymentTransactionDto>> {
    const { data } = await api.get<PageResponse<PaymentTransactionDto>>('/api/payments/history', {
      params: { page, size, ...(status ? { status } : {}) },
    })
    return data
  },

  async getUsageSummary(): Promise<UsageSummaryDto> {
    const { data } = await api.get<UsageSummaryDto>('/api/payments/usage')
    return data
  },

  async getUsageHistory(
    page = 0,
    size = 20,
    filters?: { feature?: string; fromDate?: string; toDate?: string }
  ): Promise<PageResponse<AiUsageRecordDto>> {
    const { data } = await api.get<PageResponse<AiUsageRecordDto>>('/api/payments/usage/history', {
      params: {
        page,
        size,
        ...(filters?.feature && filters.feature !== 'ALL' ? { feature: filters.feature } : {}),
        ...(filters?.fromDate ? { fromDate: filters.fromDate } : {}),
        ...(filters?.toDate ? { toDate: filters.toDate } : {}),
      },
    })
    return data
  },

  async cancelSubscription(): Promise<BillingOverviewDto> {
    const { data } = await api.post<BillingOverviewDto>('/api/payments/subscriptions/cancel', {})
    return data
  },

  // Admin endpoints
  async getAdminOverview(): Promise<AdminOverviewDto> {
    const { data } = await api.get<AdminOverviewDto>('/api/admin/billing/overview')
    return data
  },

  async searchUsers(query = ''): Promise<AdminUserRowDto[]> {
    const { data } = await api.get<AdminUserRowDto[]>('/api/admin/billing/users', {
      params: { query },
    })
    return data
  },

  async grantSubscription(payload: {
    userId: string
    planCode: PlanCode
    durationDays: number
    source: SubscriptionSource
    reason: string
  }): Promise<unknown> {
    const { data } = await api.post('/api/admin/billing/subscriptions/grant', payload)
    return data
  },

  async extendSubscription(subscriptionId: string, extendDays: number, reason: string): Promise<unknown> {
    const { data } = await api.post(`/api/admin/billing/subscriptions/${subscriptionId}/extend`, {
      extendDays,
      reason,
    })
    return data
  },

  async revokeSubscription(subscriptionId: string, reason: string): Promise<unknown> {
    const { data } = await api.post(`/api/admin/billing/subscriptions/${subscriptionId}/revoke`, {
      reason,
    })
    return data
  },

  async refundTransaction(paymentTransactionId: string, reason: string, amountMinor?: number): Promise<PaymentTransactionDto> {
    const { data } = await api.post<PaymentTransactionDto>('/api/payments/refunds', {
      paymentTransactionId,
      reason,
      ...(amountMinor ? { amountMinor } : {}),
    })
    return data
  },

  async getAdminTransactions(page = 0, size = 20, mode?: PaymentMode): Promise<PageResponse<PaymentTransactionDto>> {
    const { data } = await api.get<PageResponse<PaymentTransactionDto>>('/api/admin/billing/transactions', {
      params: { page, size, ...(mode ? { mode } : {}) },
    })
    return data
  },

  async getAdminUsageReport(): Promise<AdminUsageCostReportDto> {
    const { data } = await api.get<AdminUsageCostReportDto>('/api/admin/billing/usage/report')
    return data
  },

  async getAdminUsageRecords(page = 0, size = 25): Promise<PageResponse<AiUsageRecordDto>> {
    const { data } = await api.get<PageResponse<AiUsageRecordDto>>('/api/admin/billing/usage/records', {
      params: { page, size },
    })
    return data
  },

  async getAdminWebhooks(page = 0, size = 20, status?: string): Promise<PageResponse<WebhookEventDto>> {
    const { data } = await api.get<PageResponse<WebhookEventDto>>('/api/admin/billing/webhooks', {
      params: { page, size, ...(status ? { status } : {}) },
    })
    return data
  },

  async retryAdminWebhook(webhookEventId: string): Promise<WebhookEventDto> {
    const { data } = await api.post<WebhookEventDto>(`/api/admin/billing/webhooks/${webhookEventId}/retry`, {})
    return data
  },

  async getAdminJobs(page = 0, size = 25): Promise<PageResponse<ScheduledJobExecutionDto>> {
    const { data } = await api.get<PageResponse<ScheduledJobExecutionDto>>('/api/admin/billing/jobs', {
      params: { page, size },
    })
    return data
  },

  async triggerAdminJob(jobName: string): Promise<{ jobName: string; processedCount: number }> {
    const { data } = await api.post<{ jobName: string; processedCount: number }>(
      `/api/admin/billing/jobs/${jobName}/trigger`,
      {}
    )
    return data
  },

  async getAdminPlans(): Promise<PlanDto[]> {
    const { data } = await api.get<PlanDto[]>('/api/admin/billing/plans')
    return data
  },

  async updateAdminPlan(
    planCode: PlanCode,
    payload: {
      name: string
      description: string
      amountMinor: number
      durationDays: number
      featureLimits: Record<string, unknown>
      active: boolean
    }
  ): Promise<PlanDto> {
    const { data } = await api.put<PlanDto>(`/api/admin/billing/plans/${planCode}`, payload)
    return data
  },
}
