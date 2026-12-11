import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { Cpu, DollarSign, Layers, AlertCircle } from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import {
  AdminEmptyState,
  AdminErrorState,
  AdminSkeleton,
  AdminStatCard,
  PlanBadge,
  StatusBadge,
} from '../components/AdminUi'
import { DistributionListChart, TrendBarChart } from '../components/AdminCharts'
import { billingApi } from '@/features/billing/services/billingApi'
import { getErrorMessage } from '@/core/api/apiClient'

export default function AdminAiUsagePage() {
  const navigate = useNavigate()
  const [page, setPage] = useState(0)

  const reportQuery = useQuery({
    queryKey: ['admin', 'ai-usage-report'],
    queryFn: adminApi.getUsageReport,
  })

  const recordsQuery = useQuery({
    queryKey: ['admin', 'ai-usage-records', page],
    queryFn: () => billingApi.getAdminUsageRecords(page, 25),
  })

  const report = reportQuery.data

  return (
    <AdminLayout
      title="AI Usage & Cost Accounting"
      subtitle="Token metering, versioned model pricing, service/feature breakdown, and quota overages."
    >
      {reportQuery.isLoading ? (
        <AdminSkeleton rows={5} />
      ) : reportQuery.error ? (
        <AdminErrorState message={getErrorMessage(reportQuery.error)} onRetry={() => reportQuery.refetch()} />
      ) : (
        report && (
          <div className="space-y-6">
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <AdminStatCard
                label="Total AI Provider Cost"
                value={`$${Number(report.totalCostUsd || 0).toFixed(4)}`}
                subvalue="Calculated via versioned model_pricing"
                icon={DollarSign}
                accent
              />
              <AdminStatCard
                label="Total AI Tokens"
                value={(report.totalTokens ?? 0).toLocaleString()}
                subvalue={`Prompt: ${(report.totalInputTokens ?? 0).toLocaleString()} · Completion: ${(report.totalOutputTokens ?? 0).toLocaleString()}`}
                icon={Cpu}
              />
              <AdminStatCard
                label="Total AI Requests"
                value={(report.totalRequests ?? 0).toLocaleString()}
                subvalue="Across Resume & Interview services"
                icon={Layers}
              />
              <AdminStatCard
                label="Users At / Exceeding Quota"
                value={report.usersExceedingQuota?.length ?? 0}
                subvalue="Active period limits reached"
                icon={AlertCircle}
              />
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <TrendBarChart
                title="Daily AI Token Consumption (30d)"
                subtitle="Total prompt + completion tokens per day"
                data={(report.dailyTrend ?? []).map((d) => ({ label: d.date, value: d.tokens }))}
                valueFormatter={(v) => `${v.toLocaleString()} tok`}
              />
              <TrendBarChart
                title="Daily AI Cost Trend (30d)"
                subtitle="Internal USD cost per day"
                data={(report.dailyTrend ?? []).map((d) => ({
                  label: d.date,
                  value: Number(d.costUsd || 0),
                }))}
                valueFormatter={(v) => `$${v.toFixed(4)}`}
                accentColor="#080908"
              />
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
              <DistributionListChart
                title="Usage by Service"
                subtitle="Token & USD share per microservice"
                items={report.byService.map((s) => ({
                  label: `${s.sourceService} (${s.requests} calls)`,
                  value: Number(s.costUsd || 0),
                  color: '#CDF22B',
                }))}
                valueFormatter={(v) => `$${v.toFixed(5)}`}
              />
              <DistributionListChart
                title="Usage by Feature"
                subtitle="Resume analysis, Career Agent, Interview eval"
                items={(report.byFeature ?? []).map((f) => ({
                  label: `${f.featureName} (${f.requests} calls)`,
                  value: Number(f.costUsd || 0),
                  color: '#080908',
                }))}
                valueFormatter={(v) => `$${v.toFixed(5)}`}
              />
              <DistributionListChart
                title="Usage by Model"
                subtitle="Provider and model cost split"
                items={report.byModel.map((m) => ({
                  label: `${m.provider} · ${m.model}`,
                  value: Number(m.costUsd || 0),
                  color: '#10B981',
                }))}
                valueFormatter={(v) => `$${v.toFixed(5)}`}
              />
            </div>

            {/* Top Users & Quota Overages */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
                <h3 className="font-heading font-bold text-sm">Top AI Consumers</h3>
                {!(report.topUsers ?? []).length ? (
                  <p className="text-xs text-[#484B46] dark:text-[#9B9E94]">No AI usage recorded yet.</p>
                ) : (
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                      <tr>
                        <th className="py-2 pr-2">User ID</th>
                        <th className="py-2 pr-2">Requests</th>
                        <th className="py-2 pr-2">Tokens</th>
                        <th className="py-2">Cost (USD)</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                      {(report.topUsers ?? []).map((u) => (
                        <tr key={u.userId}>
                          <td className="py-2 pr-2 font-mono text-[11px]">
                            <button
                              type="button"
                              onClick={() => navigate(`/admin/users/${u.userId}`)}
                              className="hover:underline cursor-pointer"
                            >
                              {u.userId}
                            </button>
                          </td>
                          <td className="py-2 pr-2 font-mono">{u.requests}</td>
                          <td className="py-2 pr-2 font-mono">
                            {(u.inputTokens + u.outputTokens).toLocaleString()}
                          </td>
                          <td className="py-2 font-mono font-bold">${Number(u.costUsd || 0).toFixed(5)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>

              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
                <h3 className="font-heading font-bold text-sm">Users Reaching Monthly Quota</h3>
                {!(report.usersExceedingQuota ?? []).length ? (
                  <p className="text-xs text-[#484B46] dark:text-[#9B9E94]">No active users at quota limit.</p>
                ) : (
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                      <tr>
                        <th className="py-2 pr-2">User ID</th>
                        <th className="py-2 pr-2">Feature</th>
                        <th className="py-2 pr-2">Plan</th>
                        <th className="py-2">Usage</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                      {(report.usersExceedingQuota ?? []).map((q, idx) => (
                        <tr key={`${q.userId}-${q.featureKey}-${idx}`}>
                          <td className="py-2 pr-2 font-mono text-[11px]">
                            <button
                              type="button"
                              onClick={() => navigate(`/admin/users/${q.userId}`)}
                              className="hover:underline cursor-pointer"
                            >
                              {q.userId}
                            </button>
                          </td>
                          <td className="py-2 pr-2 font-mono">{q.featureKey}</td>
                          <td className="py-2 pr-2">
                            <PlanBadge planCode={q.planCode} />
                          </td>
                          <td className="py-2 font-mono font-bold text-rose-600 dark:text-rose-400">
                            {q.consumedCount + q.reservedCount} / {q.limitCount}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            </div>

            {/* Raw Ledger */}
            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
              <h3 className="font-heading font-bold text-sm">AI Usage Ledger</h3>
              {!(recordsQuery.data?.content ?? []).length ? (
                <AdminEmptyState
                  title="No AI usage ledger entries"
                  description="AI usage batches pushed from Resume-RAG-Service and Interview-Service will appear here."
                />
              ) : (
                <>
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                      <tr>
                        <th className="py-2 pr-3">Timestamp</th>
                        <th className="py-2 pr-3">Service / Feature / Op</th>
                        <th className="py-2 pr-3">Model</th>
                        <th className="py-2 pr-3">Tokens (In / Out)</th>
                        <th className="py-2 pr-3">Cost (USD)</th>
                        <th className="py-2">Status</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                      {(recordsQuery.data?.content ?? []).map((r) => (
                        <tr key={r.id}>
                          <td className="py-2 pr-3 font-mono text-[11px]">
                            {new Date(r.usageTimestamp).toLocaleString()}
                          </td>
                          <td className="py-2 pr-3">
                            {r.sourceService} · {r.featureName} · {r.operationName}
                          </td>
                          <td className="py-2 pr-3 font-mono">{r.model}</td>
                          <td className="py-2 pr-3 font-mono">
                            {r.inputTokens} / {r.outputTokens}
                          </td>
                          <td className="py-2 pr-3 font-mono">${Number(r.costAmount || 0).toFixed(6)}</td>
                          <td className="py-2">
                            <StatusBadge status={r.costStatus} />
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  {(recordsQuery.data?.totalPages ?? 0) > 1 && (
                    <div className="flex justify-end gap-2 pt-2 text-xs">
                      <button
                        type="button"
                        disabled={page === 0}
                        onClick={() => setPage((p) => Math.max(0, p - 1))}
                        className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                      >
                        Previous
                      </button>
                      <button
                        type="button"
                        disabled={page + 1 >= (recordsQuery.data?.totalPages ?? 0)}
                        onClick={() => setPage((p) => p + 1)}
                        className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                      >
                        Next
                      </button>
                    </div>
                  )}
                </>
              )}
            </div>
          </div>
        )
      )}
    </AdminLayout>
  )
}
