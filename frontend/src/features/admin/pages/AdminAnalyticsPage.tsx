import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import { AdminErrorState, AdminSkeleton, AdminStatCard } from '../components/AdminUi'
import { DistributionListChart, TrendBarChart } from '../components/AdminCharts'
import { getErrorMessage } from '@/core/api/apiClient'

type DateRangePreset = 'today' | '7d' | '30d' | '90d' | 'custom'

export default function AdminAnalyticsPage() {
  const [range, setRange] = useState<DateRangePreset>('30d')
  const [customFrom, setCustomFrom] = useState('')
  const [customTo, setCustomTo] = useState('')

  const analyticsQuery = useQuery({
    queryKey: ['admin', 'analytics-page', range, customFrom, customTo],
    queryFn: () =>
      adminApi.getAnalytics({
        range,
        ...(range === 'custom' && customFrom ? { from: new Date(customFrom).toISOString() } : {}),
        ...(range === 'custom' && customTo ? { to: new Date(customTo).toISOString() } : {}),
      }),
    enabled: range !== 'custom' || (Boolean(customFrom) && Boolean(customTo)),
  })

  const authOverviewQuery = useQuery({
    queryKey: ['admin', 'analytics-auth-overview', range],
    queryFn: () => adminApi.getAuthOverview(range === '90d' ? 90 : range === '7d' ? 7 : 30),
  })

  const data = analyticsQuery.data
  const auth = authOverviewQuery.data

  return (
    <AdminLayout
      title="Platform Analytics"
      subtitle="User growth, paid conversion, revenue velocity, AI usage trends, and Resume/Interview activity."
      actions={
        <div className="flex flex-wrap items-center gap-2 text-xs">
          {(['today', '7d', '30d', '90d', 'custom'] as DateRangePreset[]).map((r) => (
            <button
              key={r}
              type="button"
              onClick={() => setRange(r)}
              className={`px-3 py-1.5 rounded-lg font-bold cursor-pointer ${
                range === r
                  ? 'bg-[#CDF22B] text-[#080908]'
                  : 'bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621]'
              }`}
            >
              {r === 'today' ? 'Today' : r.toUpperCase()}
            </button>
          ))}
        </div>
      }
    >
      {range === 'custom' && (
        <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 flex flex-wrap gap-3 text-xs items-end">
          <label className="space-y-1">
            <span className="block font-semibold">From</span>
            <input
              type="date"
              value={customFrom}
              onChange={(e) => setCustomFrom(e.target.value)}
              className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
            />
          </label>
          <label className="space-y-1">
            <span className="block font-semibold">To</span>
            <input
              type="date"
              value={customTo}
              onChange={(e) => setCustomTo(e.target.value)}
              className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
            />
          </label>
        </div>
      )}

      {analyticsQuery.isLoading ? (
        <AdminSkeleton />
      ) : analyticsQuery.error ? (
        <AdminErrorState message={getErrorMessage(analyticsQuery.error)} onRetry={() => analyticsQuery.refetch()} />
      ) : (
        data && (
          <div className="space-y-6">
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <AdminStatCard
                label="Paid Conversion Rate"
                value={`${data.conversionRate}%`}
                subvalue="PRO + PRO_PLUS share of total users"
                accent
              />
              <AdminStatCard
                label="Payment Success Rate"
                value={`${data.paymentSuccessRate}%`}
                subvalue={`${data.succeededPayments} OK / ${data.failedPayments} failed`}
              />
              <AdminStatCard
                label="Resume Activity"
                value={data.resumeActivity?.available ? (data.resumeActivity.totalResumes ?? 0) : 'N/A'}
                subvalue={
                  data.resumeActivity?.available
                    ? `${data.resumeActivity.totalJobMatches ?? 0} job matches · ${data.resumeActivity.totalAgentMessages ?? 0} agent msgs`
                    : 'Resume service unavailable'
                }
              />
              <AdminStatCard
                label="Interview Activity"
                value={data.interviewActivity?.available ? (data.interviewActivity.totalSessions ?? 0) : 'N/A'}
                subvalue={
                  data.interviewActivity?.available
                    ? `${data.interviewActivity.completedSessions ?? 0} completed · Avg ${data.interviewActivity.averageOverallScore ?? '—'}`
                    : 'Interview service unavailable'
                }
              />
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <TrendBarChart
                title="User Growth Trend"
                subtitle="Daily registrations in selected window"
                data={(auth?.registrationTrend ?? []).map((p) => ({ label: p.date, value: p.count }))}
              />
              <TrendBarChart
                title="Revenue Trend (INR)"
                subtitle="Daily succeeded live + test payment volume"
                data={data.revenueTrend.map((p) => ({
                  label: p.date,
                  value: Math.round((p.liveRevenueMinor + p.testVolumeMinor) / 100),
                }))}
                valueFormatter={(v) => `₹${v.toLocaleString('en-IN')}`}
                accentColor="#080908"
              />
              <TrendBarChart
                title="AI Usage & Cost Trend"
                subtitle="Daily USD spend across all AI models"
                data={data.aiTrend.map((p) => ({ label: p.date, value: Number(p.costUsd || 0) }))}
                valueFormatter={(v) => `$${v.toFixed(4)}`}
              />
              <DistributionListChart
                title="FREE vs PRO vs PRO_PLUS Distribution"
                subtitle="Registered user entitlement split"
                items={[
                  { label: 'FREE', value: Number(data.planDistribution?.FREE ?? 0), color: '#94A3B8' },
                  { label: 'PRO', value: Number(data.planDistribution?.PRO ?? 0), color: '#CDF22B' },
                  { label: 'PRO_PLUS', value: Number(data.planDistribution?.PRO_PLUS ?? 0), color: '#080908' },
                ]}
              />
              {data.resumeActivity?.available && (
                <TrendBarChart
                  title="Resume Uploads Trend"
                  subtitle="Daily resume uploads in Resume-RAG-Service"
                  data={(data.resumeActivity.dailyTrend ?? []).map((p) => ({ label: p.date, value: p.count }))}
                />
              )}
              {data.interviewActivity?.available && (
                <TrendBarChart
                  title="Interview Sessions Trend"
                  subtitle="Daily interview sessions in Interview-Service"
                  data={(data.interviewActivity.dailyTrend ?? []).map((p) => ({ label: p.date, value: p.count }))}
                  accentColor="#10B981"
                />
              )}
            </div>
          </div>
        )
      )}
    </AdminLayout>
  )
}
