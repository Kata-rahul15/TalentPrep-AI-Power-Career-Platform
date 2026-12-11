import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Download } from 'lucide-react'
import AdminLayout from '@/features/admin/components/AdminLayout'
import { adminApi } from '@/features/admin/services/adminApi'
import {
  AdminEmptyState,
  AdminErrorState,
  AdminSkeleton,
  AdminStatCard,
  StatusBadge,
} from '@/features/admin/components/AdminUi'
import ConfirmActionModal from '@/features/admin/components/ConfirmActionModal'
import { billingApi, formatMinorCurrency } from '../services/billingApi'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PaymentMode, PaymentStatus, PlanDto } from '../types/billing.types'

type BillingTab = 'transactions' | 'ops' | 'plans'

export default function AdminBillingPage() {
  const queryClient = useQueryClient()
  const { showToast } = useAuth()
  const [tab, setTab] = useState<BillingTab>('transactions')
  const [txModeFilter, setTxModeFilter] = useState<PaymentMode | ''>('')
  const [txStatusFilter, setTxStatusFilter] = useState<PaymentStatus | ''>('')
  const [txSearch, setTxSearch] = useState('')
  const [txPage, setTxPage] = useState(0)
  const [refundTxId, setRefundTxId] = useState<string | null>(null)
  const [editingPlan, setEditingPlan] = useState<PlanDto | null>(null)

  const overviewQuery = useQuery({
    queryKey: ['admin-billing', 'overview'],
    queryFn: adminApi.getBillingOverview,
  })

  const txsQuery = useQuery({
    queryKey: ['admin-billing', 'transactions', txModeFilter, txStatusFilter, txSearch, txPage],
    queryFn: () =>
      adminApi.listTransactions({
        mode: txModeFilter || undefined,
        status: txStatusFilter || undefined,
        query: txSearch || undefined,
        page: txPage,
        size: 20,
      }),
    enabled: tab === 'transactions',
  })

  const webhooksQuery = useQuery({
    queryKey: ['admin-billing', 'webhooks'],
    queryFn: () => billingApi.getAdminWebhooks(0, 20),
    enabled: tab === 'ops',
  })

  const jobsQuery = useQuery({
    queryKey: ['admin-billing', 'jobs'],
    queryFn: () => billingApi.getAdminJobs(0, 25),
    enabled: tab === 'ops',
  })

  const plansQuery = useQuery({
    queryKey: ['admin-billing', 'plans'],
    queryFn: billingApi.getAdminPlans,
    enabled: tab === 'plans',
  })

  const refundMutation = useMutation({
    mutationFn: ({ txId, reason }: { txId: string; reason: string }) =>
      billingApi.refundTransaction(txId, reason),
    onSuccess: () => {
      setRefundTxId(null)
      queryClient.invalidateQueries({ queryKey: ['admin-billing'] })
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Refund processed and entitlement updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const triggerJobMutation = useMutation({
    mutationFn: billingApi.triggerAdminJob,
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['admin-billing', 'jobs'] })
      queryClient.invalidateQueries({ queryKey: ['admin-billing', 'webhooks'] })
      showToast(`${res.jobName} processed ${res.processedCount} item(s).`, 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const retryWebhookMutation = useMutation({
    mutationFn: billingApi.retryAdminWebhook,
    onSuccess: (ev) => {
      queryClient.invalidateQueries({ queryKey: ['admin-billing', 'webhooks'] })
      showToast(`Webhook ${ev.providerEventId} status: ${ev.processingStatus}`, 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const updatePlanMutation = useMutation({
    mutationFn: (p: PlanDto) =>
      billingApi.updateAdminPlan(p.planCode, {
        name: p.name,
        description: p.description || '',
        amountMinor: p.amountMinor,
        durationDays: p.durationDays,
        featureLimits: p.featureLimits,
        active: p.active,
      }),
    onSuccess: () => {
      setEditingPlan(null)
      queryClient.invalidateQueries({ queryKey: ['admin-billing', 'plans'] })
      queryClient.invalidateQueries({ queryKey: ['billing', 'plans'] })
      showToast('Plan updated and audited.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const handleExportCsv = async () => {
    try {
      const csv = await adminApi.exportTransactionsCsv({
        mode: txModeFilter || undefined,
        status: txStatusFilter || undefined,
        query: txSearch || undefined,
      })
      const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `talentprep-transactions-${new Date().toISOString().slice(0, 10)}.csv`
      a.click()
      URL.revokeObjectURL(url)
      showToast('Billing report exported.', 'success')
    } catch (err) {
      showToast(getErrorMessage(err), 'error')
    }
  }

  const overview = overviewQuery.data

  return (
    <AdminLayout
      title="Billing & Razorpay Operations"
      subtitle="Monitor live vs test revenue, inspect Razorpay payments, process refunds, and manage billing workers."
      actions={
        <button
          type="button"
          onClick={handleExportCsv}
          className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold cursor-pointer"
        >
          <Download className="w-3.5 h-3.5" />
          Export CSV
        </button>
      }
    >
      {overview && (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          <AdminStatCard label="Net Live Revenue" value={formatMinorCurrency(overview.netLiveRevenueMinor)} accent />
          <AdminStatCard
            label="Test Mode Volume (Excluded)"
            value={formatMinorCurrency(overview.testModeVolumeMinor)}
            subvalue={`Dummy: ${formatMinorCurrency(overview.dummyModeVolumeMinor)}`}
          />
          <AdminStatCard
            label="Payments (OK / Failed)"
            value={`${overview.succeededPaymentsCount} / ${overview.failedPaymentsCount}`}
            subvalue={`Refunded (Live): ${formatMinorCurrency(overview.liveRefundedMinor)}`}
          />
          <AdminStatCard
            label="Worker & Webhook Alerts"
            value={overview.failedWebhooksCount + overview.failedJobsCount + overview.deadLetterOutboxCount}
            subvalue={`Webhooks: ${overview.failedWebhooksCount} · Jobs: ${overview.failedJobsCount}`}
          />
        </div>
      )}

      <div className="flex flex-wrap gap-2">
        {(
          [
            { id: 'transactions', label: 'Transactions & Refunds' },
            { id: 'ops', label: 'Webhooks & Scheduled Jobs' },
            { id: 'plans', label: 'Plan Configuration' },
          ] as Array<{ id: BillingTab; label: string }>
        ).map((t) => (
          <button
            key={t.id}
            type="button"
            onClick={() => setTab(t.id)}
            className={`px-3.5 py-2 rounded-lg text-xs font-bold cursor-pointer transition-colors ${
              tab === t.id
                ? 'bg-[#CDF22B] text-[#080908]'
                : 'bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621]'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'transactions' && (
        <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3 text-xs">
            <input
              type="search"
              value={txSearch}
              onChange={(e) => {
                setTxSearch(e.target.value)
                setTxPage(0)
              }}
              placeholder="Search payment ID or user UUID..."
              className="w-full sm:w-72 px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
            />
            <div className="flex flex-wrap gap-2">
              <select
                value={txModeFilter}
                onChange={(e) => {
                  setTxModeFilter(e.target.value as PaymentMode | '')
                  setTxPage(0)
                }}
                className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
              >
                <option value="">All Modes</option>
                <option value="LIVE">LIVE</option>
                <option value="TEST">TEST</option>
                <option value="DUMMY">DUMMY</option>
              </select>
              <select
                value={txStatusFilter}
                onChange={(e) => {
                  setTxStatusFilter(e.target.value as PaymentStatus | '')
                  setTxPage(0)
                }}
                className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
              >
                <option value="">All Statuses</option>
                <option value="SUCCEEDED">SUCCEEDED</option>
                <option value="FAILED">FAILED</option>
                <option value="PENDING">PENDING</option>
                <option value="CANCELLED">CANCELLED</option>
              </select>
            </div>
          </div>

          {txsQuery.isLoading ? (
            <AdminSkeleton rows={5} />
          ) : txsQuery.error ? (
            <AdminErrorState message={getErrorMessage(txsQuery.error)} onRetry={() => txsQuery.refetch()} />
          ) : !(txsQuery.data?.content ?? []).length ? (
            <AdminEmptyState title="No transactions" description="No payment transactions match your filter." />
          ) : (
            <>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                    <tr>
                      <th className="py-2 pr-3">Time</th>
                      <th className="py-2 pr-3">Payment ID</th>
                      <th className="py-2 pr-3">User ID</th>
                      <th className="py-2 pr-3">Amount</th>
                      <th className="py-2 pr-3">Mode</th>
                      <th className="py-2 pr-3">Status</th>
                      <th className="py-2 pr-3">Refund</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                    {(txsQuery.data?.content ?? []).map((tx) => (
                      <tr key={tx.transactionId}>
                        <td className="py-2.5 pr-3">{new Date(tx.createdAt).toLocaleString()}</td>
                        <td className="py-2.5 pr-3 font-mono">{tx.providerPaymentId || tx.providerOrderId}</td>
                        <td className="py-2.5 pr-3 font-mono text-[11px]">{tx.userId}</td>
                        <td className="py-2.5 pr-3 font-mono font-bold">
                          {formatMinorCurrency(tx.amountMinor, tx.currency)}
                        </td>
                        <td className="py-2.5 pr-3 font-mono">{tx.paymentMode}</td>
                        <td className="py-2.5 pr-3">
                          <StatusBadge status={tx.status} />
                        </td>
                        <td className="py-2.5 pr-3">
                          {tx.status === 'SUCCEEDED' && tx.refundStatus === 'NONE' ? (
                            <button
                              type="button"
                              onClick={() => setRefundTxId(tx.transactionId)}
                              className="px-2.5 py-1 rounded border border-rose-400 text-rose-600 font-semibold cursor-pointer"
                            >
                              Refund
                            </button>
                          ) : (
                            tx.refundStatus
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {(txsQuery.data?.totalPages ?? 0) > 1 && (
                <div className="flex justify-end gap-2 text-xs pt-2">
                  <button
                    type="button"
                    disabled={txPage === 0}
                    onClick={() => setTxPage((p) => Math.max(0, p - 1))}
                    className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                  >
                    Previous
                  </button>
                  <button
                    type="button"
                    disabled={txPage + 1 >= (txsQuery.data?.totalPages ?? 0)}
                    onClick={() => setTxPage((p) => p + 1)}
                    className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                  >
                    Next
                  </button>
                </div>
              )}
            </>
          )}
        </div>
      )}

      {tab === 'ops' && (
        <div className="space-y-6">
          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-heading font-bold text-sm">Scheduled Workers</h3>
              <div className="flex flex-wrap gap-2">
                {[
                  'OUTBOX_DELIVERY',
                  'AI_TOKEN_COST_CALCULATION',
                  'PAYMENT_RECONCILIATION',
                  'WEBHOOK_RETRY_RECOVERY',
                  'SUBSCRIPTION_EXPIRATION',
                ].map((j) => (
                  <button
                    key={j}
                    type="button"
                    onClick={() => triggerJobMutation.mutate(j)}
                    className="px-2.5 py-1 rounded bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-[11px] font-bold cursor-pointer"
                  >
                    Run {j}
                  </button>
                ))}
              </div>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                  <tr>
                    <th className="py-2 pr-3">Job</th>
                    <th className="py-2 pr-3">Status</th>
                    <th className="py-2 pr-3">Processed</th>
                    <th className="py-2 pr-3">Started</th>
                    <th className="py-2 pr-3">Error</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                  {(jobsQuery.data?.content ?? []).map((j) => (
                    <tr key={j.id}>
                      <td className="py-2 pr-3 font-mono">{j.jobName}</td>
                      <td className="py-2 pr-3">
                        <StatusBadge status={j.status} />
                      </td>
                      <td className="py-2 pr-3 font-mono">{j.processedCount}</td>
                      <td className="py-2 pr-3">{new Date(j.startedAt).toLocaleString()}</td>
                      <td className="py-2 pr-3 text-rose-500">{j.errorMessage || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>

          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
            <h3 className="font-heading font-bold text-sm">Webhook Events</h3>
            <table className="w-full text-left text-xs">
              <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                <tr>
                  <th className="py-2 pr-3">Event ID</th>
                  <th className="py-2 pr-3">Type</th>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2 pr-3">Attempts</th>
                  <th className="py-2 pr-3">Received</th>
                  <th className="py-2 pr-3">Error</th>
                  <th className="py-2 pr-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {(webhooksQuery.data?.content ?? []).map((w) => (
                  <tr key={w.id}>
                    <td className="py-2 pr-3 font-mono">{w.providerEventId}</td>
                    <td className="py-2 pr-3">{w.eventType}</td>
                    <td className="py-2 pr-3">
                      <StatusBadge status={w.processingStatus} />
                    </td>
                    <td className="py-2 pr-3 font-mono">{w.attempts}</td>
                    <td className="py-2 pr-3">{new Date(w.receivedAt).toLocaleString()}</td>
                    <td className="py-2 pr-3 text-rose-500 max-w-xs truncate">{w.lastError || '—'}</td>
                    <td className="py-2 pr-3 text-right">
                      {w.processingStatus !== 'PROCESSED' && w.processingStatus !== 'DUPLICATE' ? (
                        <button
                          type="button"
                          disabled={retryWebhookMutation.isPending}
                          onClick={() => retryWebhookMutation.mutate(w.id)}
                          className="px-2 py-1 rounded bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-[10px] font-bold cursor-pointer disabled:opacity-50"
                        >
                          Retry
                        </button>
                      ) : (
                        '—'
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'plans' && (
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          {(plansQuery.data ?? []).map((p) => (
            <div
              key={p.id}
              className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 text-xs"
            >
              <div className="flex items-center justify-between">
                <span className="font-heading font-black text-base">{p.planCode}</span>
                <span className="font-mono font-bold">{formatMinorCurrency(p.amountMinor, p.currency)}</span>
              </div>
              <p className="text-[#383B36] dark:text-[#BDB9AF]">{p.description}</p>
              <div className="font-mono text-[11px] bg-[#FAF8F3] dark:bg-[#181A16] p-2.5 rounded">
                Resumes: {String(p.featureLimits?.resumeUploadsPerMonth ?? 0)}/mo · Interviews:{' '}
                {String(p.featureLimits?.interviewSessionsPerMonth ?? 0)}/mo
              </div>
              <button
                type="button"
                onClick={() => setEditingPlan({ ...p, featureLimits: { ...p.featureLimits } })}
                className="px-3 py-1.5 rounded bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] font-bold cursor-pointer"
              >
                Edit Config
              </button>
            </div>
          ))}

          {editingPlan && (
            <div className="md:col-span-3 rounded-xl border border-[#080908] dark:border-[#CDF22B] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 text-xs">
              <h3 className="font-heading font-bold text-sm">Editing {editingPlan.planCode}</h3>
              <div className="grid grid-cols-1 sm:grid-cols-4 gap-3">
                <label className="space-y-1">
                  <span>Price (minor paise)</span>
                  <input
                    type="number"
                    value={editingPlan.amountMinor}
                    onChange={(e) => setEditingPlan({ ...editingPlan, amountMinor: Number(e.target.value) })}
                    className="w-full px-3 py-2 rounded border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                  />
                </label>
                <label className="space-y-1">
                  <span>Duration (days)</span>
                  <input
                    type="number"
                    value={editingPlan.durationDays}
                    onChange={(e) => setEditingPlan({ ...editingPlan, durationDays: Number(e.target.value) })}
                    className="w-full px-3 py-2 rounded border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                  />
                </label>
                <label className="space-y-1">
                  <span>Resume Uploads / mo</span>
                  <input
                    type="number"
                    value={Number(editingPlan.featureLimits.resumeUploadsPerMonth ?? 0)}
                    onChange={(e) =>
                      setEditingPlan({
                        ...editingPlan,
                        featureLimits: {
                          ...editingPlan.featureLimits,
                          resumeUploadsPerMonth: Number(e.target.value),
                        },
                      })
                    }
                    className="w-full px-3 py-2 rounded border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                  />
                </label>
                <label className="space-y-1">
                  <span>Interviews / mo</span>
                  <input
                    type="number"
                    value={Number(editingPlan.featureLimits.interviewSessionsPerMonth ?? 0)}
                    onChange={(e) =>
                      setEditingPlan({
                        ...editingPlan,
                        featureLimits: {
                          ...editingPlan.featureLimits,
                          interviewSessionsPerMonth: Number(e.target.value),
                        },
                      })
                    }
                    className="w-full px-3 py-2 rounded border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                  />
                </label>
              </div>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() => updatePlanMutation.mutate(editingPlan)}
                  className="px-4 py-2 rounded bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] font-bold cursor-pointer"
                >
                  Save Plan
                </button>
                <button
                  type="button"
                  onClick={() => setEditingPlan(null)}
                  className="px-4 py-2 rounded border border-[#E5E0D5] dark:border-[#232621] font-semibold cursor-pointer"
                >
                  Cancel
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <ConfirmActionModal
        open={Boolean(refundTxId)}
        title="Initiate Payment Refund?"
        description="Processes a full refund via the payment provider and revokes any active paid subscription associated with this transaction."
        confirmLabel="Confirm Refund"
        destructive={true}
        requireReason={true}
        defaultReason="Admin-initiated refund"
        isPending={refundMutation.isPending}
        onCancel={() => setRefundTxId(null)}
        onConfirm={(reason) => {
          if (refundTxId) {
            refundMutation.mutate({ txId: refundTxId, reason })
          }
        }}
      />
    </AdminLayout>
  )
}
