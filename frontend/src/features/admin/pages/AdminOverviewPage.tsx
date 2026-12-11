import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import {
  Users,
  UserCheck,
  CreditCard,
  Cpu,
  Layers,
  ShieldAlert,
  ArrowRight,
  Activity,
} from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import {
  AdminErrorState,
  AdminSkeleton,
  AdminStatCard,
  PlanBadge,
  StatusBadge,
} from '../components/AdminUi'
import { DistributionListChart, TrendBarChart } from '../components/AdminCharts'
import { formatMinorCurrency } from '@/features/billing/services/billingApi'
import { getErrorMessage } from '@/core/api/apiClient'

export default function AdminOverviewPage() {
  const navigate = useNavigate()

  const authOverviewQuery = useQuery({
    queryKey: ['admin', 'auth-overview'],
    queryFn: () => adminApi.getAuthOverview(30),
  })

  const billingOverviewQuery = useQuery({
    queryKey: ['admin', 'billing-overview'],
    queryFn: adminApi.getBillingOverview,
  })

  const analyticsQuery = useQuery({
    queryKey: ['admin', 'analytics', '30d'],
    queryFn: () => adminApi.getAnalytics({ range: '30d' }),
  })

  const healthQuery = useQuery({
    queryKey: ['admin', 'services-health'],
    queryFn: adminApi.getServicesHealth,
  })

  const recentUsersQuery = useQuery({
    queryKey: ['admin', 'recent-users'],
    queryFn: () => adminApi.listUsers({ page: 0, size: 5, sortBy: 'createdAt', sortDir: 'desc' }),
  })

  const recentTxsQuery = useQuery({
    queryKey: ['admin', 'recent-txs'],
    queryFn: () => adminApi.listTransactions({ page: 0, size: 5 }),
  })

  const recentAuditQuery = useQuery({
    queryKey: ['admin', 'recent-auth-audit'],
    queryFn: () => adminApi.getAuthAuditLogs({ page: 0, size: 5 }),
  })

  const isLoading = authOverviewQuery.isLoading || billingOverviewQuery.isLoading
  const error = authOverviewQuery.error || billingOverviewQuery.error

  const auth = authOverviewQuery.data
  const billing = billingOverviewQuery.data
  const analytics = analyticsQuery.data
  const health = healthQuery.data

  return (
    <AdminLayout
      title="Platform Overview"
      subtitle="Live operational telemetry across users, subscriptions, payments, AI spend, and microservice health."
      actions={
        <>
          <button
            type="button"
            onClick={() => navigate('/admin/users')}
            className="px-3.5 py-2 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold cursor-pointer inline-flex items-center gap-1.5"
          >
            Manage Users <ArrowRight className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => navigate('/admin/services')}
            className="px-3.5 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] text-xs font-semibold cursor-pointer inline-flex items-center gap-1.5"
          >
            <Activity className="w-3.5 h-3.5" />
            Service Health
          </button>
        </>
      }
    >
      {isLoading ? (
        <AdminSkeleton />
      ) : error ? (
        <AdminErrorState
          message={getErrorMessage(error)}
          onRetry={() => {
            authOverviewQuery.refetch()
            billingOverviewQuery.refetch()
          }}
        />
      ) : (
        <div className="space-y-6">
          {/* Primary Summary Cards */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <AdminStatCard
              label="Total Registered Users"
              value={auth?.totalUsers ?? 0}
              subvalue={`+${auth?.newUsersToday ?? 0} today · +${auth?.newUsersThisWeek ?? 0} 7d · +${auth?.newUsersThisMonth ?? 0} 30d`}
              icon={Users}
              accent
            />
            <AdminStatCard
              label="Active vs Restricted"
              value={auth?.activeUsers ?? 0}
              subvalue={`Blocked: ${auth?.blockedUsers ?? 0} · Suspended: ${auth?.suspendedUsers ?? 0}`}
              icon={UserCheck}
            />
            <AdminStatCard
              label="Net Live Revenue"
              value={formatMinorCurrency(billing?.netLiveRevenueMinor ?? 0)}
              subvalue={`Test Vol: ${formatMinorCurrency(billing?.testModeVolumeMinor ?? 0)} · OK/Fail: ${billing?.succeededPaymentsCount ?? 0}/${billing?.failedPaymentsCount ?? 0}`}
              icon={CreditCard}
            />
            <AdminStatCard
              label="AI Provider Cost"
              value={`$${Number(billing?.totalAiCostUsd ?? 0).toFixed(4)}`}
              subvalue={`${(billing?.totalAiTokens ?? 0).toLocaleString()} tokens (${billing?.totalAiRequests ?? 0} calls)`}
              icon={Cpu}
            />
          </div>

          {/* Secondary Summary Row */}
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-4">
            <AdminStatCard
              label="FREE / PRO / PRO_PLUS"
              value={`${auth?.freeUsers ?? 0} / ${auth?.proUsers ?? 0} / ${auth?.proPlusUsers ?? 0}`}
              subvalue="User entitlement breakdown"
              icon={Layers}
            />
            <AdminStatCard
              label="Active Subscriptions"
              value={billing?.activeSubscriptionsCount ?? 0}
              subvalue={`Expired: ${billing?.expiredSubscriptionsCount ?? 0} · Cancelled: ${billing?.cancelledSubscriptionsCount ?? 0}`}
            />
            <AdminStatCard
              label="Platform Health"
              value={health ? `${health.healthyCount} / ${health.totalCount} UP` : 'Checking...'}
              subvalue={health ? `Redis: ${health.redisUp ? 'UP' : 'DOWN'}` : 'Probing microservices'}
            />
            <AdminStatCard
              label="Operational Alerts"
              value={(billing?.failedWebhooksCount ?? 0) + (billing?.deadLetterOutboxCount ?? 0) + (billing?.failedJobsCount ?? 0)}
              subvalue={`Webhooks: ${billing?.failedWebhooksCount ?? 0} · Outbox DLQ: ${billing?.deadLetterOutboxCount ?? 0}`}
              icon={ShieldAlert}
            />
          </div>

          {/* Charts */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <TrendBarChart
              title="User Registrations (30d)"
              subtitle="Daily new signups in Authentication-Service"
              data={(auth?.registrationTrend ?? []).map((p) => ({ label: p.date, value: p.count }))}
            />
            <TrendBarChart
              title="AI Token Consumption (30d)"
              subtitle="Daily prompt + completion tokens across Resume & Interview services"
              data={(analytics?.aiTrend ?? []).map((p) => ({ label: p.date, value: p.tokens }))}
              valueFormatter={(v) => `${v.toLocaleString()} tok`}
              accentColor="#080908"
            />
            <TrendBarChart
              title="Payment Volume Trend (30d)"
              subtitle="Daily succeeded payment volume (INR)"
              data={(analytics?.revenueTrend ?? []).map((p) => ({
                label: p.date,
                value: Math.round((p.liveRevenueMinor + p.testVolumeMinor) / 100),
              }))}
              valueFormatter={(v) => `₹${v.toLocaleString('en-IN')}`}
            />
            <DistributionListChart
              title="Plan Distribution"
              subtitle="Active plan share across registered accounts"
              items={[
                { label: 'FREE', value: auth?.freeUsers ?? 0, color: '#94A3B8' },
                { label: 'PRO', value: auth?.proUsers ?? 0, color: '#CDF22B' },
                { label: 'PRO_PLUS', value: auth?.proPlusUsers ?? 0, color: '#080908' },
              ]}
            />
          </div>

          {/* Quick Actions */}
          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 flex flex-wrap items-center justify-between gap-3">
            <span className="font-heading font-bold text-xs text-[#080908] dark:text-[#FAF8F3]">
              Quick Actions
            </span>
            <div className="flex flex-wrap gap-2">
              {[
                { to: '/admin/users', label: 'View Users' },
                { to: '/admin/subscriptions', label: 'Manage Subscriptions' },
                { to: '/admin/ai-usage', label: 'Inspect AI Usage' },
                { to: '/admin/billing', label: 'Billing & Refunds' },
                { to: '/admin/audit-logs', label: 'Open Audit Logs' },
              ].map((qa) => (
                <button
                  key={qa.to}
                  type="button"
                  onClick={() => navigate(qa.to)}
                  className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16] hover:border-[#CDF22B] text-xs font-semibold cursor-pointer"
                >
                  {qa.label}
                </button>
              ))}
            </div>
          </div>

          {/* Recent Activity Tables */}
          <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 space-y-3">
              <div className="flex items-center justify-between">
                <h3 className="font-heading font-bold text-sm">Recent Registrations</h3>
                <button
                  type="button"
                  onClick={() => navigate('/admin/users')}
                  className="text-[11px] font-bold hover:underline cursor-pointer"
                >
                  All
                </button>
              </div>
              <div className="divide-y divide-[#E5E0D5] dark:divide-[#232621] text-xs">
                {(recentUsersQuery.data?.content ?? []).map((u) => (
                  <div
                    key={u.userId}
                    onClick={() => navigate(`/admin/users/${u.userId}`)}
                    className="py-2 flex items-center justify-between gap-2 cursor-pointer hover:opacity-80"
                  >
                    <div className="min-w-0">
                      <p className="font-semibold truncate">{u.username}</p>
                      <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94] truncate">{u.email}</p>
                    </div>
                    <PlanBadge planCode={u.planCode} />
                  </div>
                ))}
                {!recentUsersQuery.data?.content?.length && (
                  <p className="py-4 text-xs text-[#484B46] dark:text-[#9B9E94]">No registrations yet.</p>
                )}
              </div>
            </div>

            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 space-y-3">
              <div className="flex items-center justify-between">
                <h3 className="font-heading font-bold text-sm">Recent Payments</h3>
                <button
                  type="button"
                  onClick={() => navigate('/admin/billing')}
                  className="text-[11px] font-bold hover:underline cursor-pointer"
                >
                  All
                </button>
              </div>
              <div className="divide-y divide-[#E5E0D5] dark:divide-[#232621] text-xs">
                {(recentTxsQuery.data?.content ?? []).map((tx) => (
                  <div key={tx.transactionId} className="py-2 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="font-mono font-bold">
                        {formatMinorCurrency(tx.amountMinor, tx.currency)} · {tx.paymentMode}
                      </p>
                      <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94] truncate">
                        {new Date(tx.createdAt).toLocaleString()}
                      </p>
                    </div>
                    <StatusBadge status={tx.status} />
                  </div>
                ))}
                {!recentTxsQuery.data?.content?.length && (
                  <p className="py-4 text-xs text-[#484B46] dark:text-[#9B9E94]">No payment transactions yet.</p>
                )}
              </div>
            </div>

            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 space-y-3">
              <div className="flex items-center justify-between">
                <h3 className="font-heading font-bold text-sm">Recent Admin Actions</h3>
                <button
                  type="button"
                  onClick={() => navigate('/admin/audit-logs')}
                  className="text-[11px] font-bold hover:underline cursor-pointer"
                >
                  All
                </button>
              </div>
              <div className="divide-y divide-[#E5E0D5] dark:divide-[#232621] text-xs">
                {(recentAuditQuery.data?.content ?? []).map((log) => (
                  <div key={log.id} className="py-2 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="font-mono font-bold truncate">{log.action}</p>
                      <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94] truncate">
                        {log.targetEmail || log.adminEmail}
                      </p>
                    </div>
                    <StatusBadge status={log.result} />
                  </div>
                ))}
                {!recentAuditQuery.data?.content?.length && (
                  <p className="py-4 text-xs text-[#484B46] dark:text-[#9B9E94]">No admin actions logged yet.</p>
                )}
              </div>
            </div>
          </div>
        </div>
      )}
    </AdminLayout>
  )
}
