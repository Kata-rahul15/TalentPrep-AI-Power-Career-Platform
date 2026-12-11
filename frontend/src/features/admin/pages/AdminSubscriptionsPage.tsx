import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import {
  AdminEmptyState,
  AdminErrorState,
  AdminSkeleton,
  PlanBadge,
  StatusBadge,
} from '../components/AdminUi'
import ConfirmActionModal from '../components/ConfirmActionModal'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PlanCode, SubscriptionSource, SubscriptionStatus } from '@/features/billing/types/billing.types'

export default function AdminSubscriptionsPage() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { showToast } = useAuth()

  const [statusFilter, setStatusFilter] = useState<SubscriptionStatus | ''>('')
  const [planFilter, setPlanFilter] = useState<PlanCode | ''>('')
  const [sourceFilter, setSourceFilter] = useState<SubscriptionSource | ''>('')
  const [page, setPage] = useState(0)

  // Grant form
  const [grantUserId, setGrantUserId] = useState('')
  const [grantPlan, setGrantPlan] = useState<PlanCode>('PRO')
  const [grantDays, setGrantDays] = useState(30)
  const [grantSource, setGrantSource] = useState<SubscriptionSource>('ADMIN_GRANTED')
  const [grantReason, setGrantReason] = useState('Manual admin grant')

  const [subAction, setSubAction] = useState<{
    type: 'extend' | 'revoke'
    subscriptionId: string
    days?: number
    title: string
    desc: string
  } | null>(null)

  const subsQuery = useQuery({
    queryKey: ['admin', 'subscriptions', statusFilter, planFilter, sourceFilter, page],
    queryFn: () =>
      adminApi.listSubscriptions({
        status: statusFilter || undefined,
        planCode: planFilter || undefined,
        source: sourceFilter || undefined,
        page,
        size: 20,
      }),
  })

  const grantMutation = useMutation({
    mutationFn: adminApi.billing.grantSubscription,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Subscription granted.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const extendMutation = useMutation({
    mutationFn: ({ id, days, reason }: { id: string; days: number; reason: string }) =>
      adminApi.billing.extendSubscription(id, days, reason),
    onSuccess: () => {
      setSubAction(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Subscription extended.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const revokeMutation = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) =>
      adminApi.billing.revokeSubscription(id, reason),
    onSuccess: () => {
      setSubAction(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Subscription revoked and downgraded to FREE.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const subs = subsQuery.data?.content ?? []
  const totalPages = subsQuery.data?.totalPages ?? 0

  return (
    <AdminLayout
      title="Subscriptions Management"
      subtitle="Inspect all active, expired, cancelled, and revoked subscriptions; grant, extend, or revoke access."
    >
      {/* Manual Grant Panel */}
      <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3">
        <h2 className="font-heading font-bold text-sm">Grant or Upgrade Subscription</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3 text-xs">
          <input
            type="text"
            value={grantUserId}
            onChange={(e) => setGrantUserId(e.target.value)}
            placeholder="Target User UUID"
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent font-mono"
          />
          <select
            value={grantPlan}
            onChange={(e) => setGrantPlan(e.target.value as PlanCode)}
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
          >
            <option value="FREE">FREE</option>
            <option value="PRO">PRO</option>
            <option value="PRO_PLUS">PRO_PLUS</option>
          </select>
          <input
            type="number"
            min={1}
            max={365}
            value={grantDays}
            onChange={(e) => setGrantDays(Number(e.target.value) || 30)}
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
          />
          <select
            value={grantSource}
            onChange={(e) => setGrantSource(e.target.value as SubscriptionSource)}
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
          >
            <option value="ADMIN_GRANTED">ADMIN_GRANTED</option>
            <option value="PROMOTIONAL">PROMOTIONAL</option>
          </select>
          <input
            type="text"
            value={grantReason}
            onChange={(e) => setGrantReason(e.target.value)}
            placeholder="Audit reason"
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
          />
        </div>
        <button
          type="button"
          disabled={!grantUserId.trim() || !grantReason.trim() || grantMutation.isPending}
          onClick={() =>
            grantMutation.mutate({
              userId: grantUserId.trim(),
              planCode: grantPlan,
              durationDays: grantDays,
              source: grantSource,
              reason: grantReason.trim(),
            })
          }
          className="px-4 py-2 rounded-lg bg-[#CDF22B] text-[#080908] text-xs font-bold cursor-pointer disabled:opacity-50"
        >
          {grantMutation.isPending ? 'Granting...' : 'Grant Subscription'}
        </button>
      </div>

      {/* Filters */}
      <div className="flex flex-wrap gap-3 text-xs">
        <select
          value={planFilter}
          onChange={(e) => {
            setPlanFilter(e.target.value as PlanCode | '')
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Plans</option>
          <option value="FREE">FREE</option>
          <option value="PRO">PRO</option>
          <option value="PRO_PLUS">PRO_PLUS</option>
        </select>
        <select
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as SubscriptionStatus | '')
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Statuses</option>
          <option value="ACTIVE">ACTIVE</option>
          <option value="EXPIRED">EXPIRED</option>
          <option value="CANCELLED">CANCELLED</option>
          <option value="REVOKED">REVOKED</option>
        </select>
        <select
          value={sourceFilter}
          onChange={(e) => {
            setSourceFilter(e.target.value as SubscriptionSource | '')
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Sources</option>
          <option value="PAID">PAID</option>
          <option value="ADMIN_GRANTED">ADMIN_GRANTED</option>
          <option value="PROMOTIONAL">PROMOTIONAL</option>
          <option value="FREE_DEFAULT">FREE_DEFAULT</option>
        </select>
      </div>

      {subsQuery.isLoading ? (
        <AdminSkeleton rows={5} />
      ) : subsQuery.error ? (
        <AdminErrorState message={getErrorMessage(subsQuery.error)} onRetry={() => subsQuery.refetch()} />
      ) : subs.length === 0 ? (
        <AdminEmptyState
          title="No subscriptions found"
          description="No subscription records match your current filters."
        />
      ) : (
        <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621]">
                <tr>
                  <th className="py-3 px-4">User ID</th>
                  <th className="py-3 px-3">Plan</th>
                  <th className="py-3 px-3">Source</th>
                  <th className="py-3 px-3">Status</th>
                  <th className="py-3 px-3">Start</th>
                  <th className="py-3 px-3">Expiry</th>
                  <th className="py-3 px-4 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {subs.map((s) => (
                  <tr key={s.id}>
                    <td className="py-3 px-4 font-mono text-[11px]">
                      <button
                        type="button"
                        onClick={() => navigate(`/admin/users/${s.userId}`)}
                        className="hover:underline cursor-pointer font-semibold"
                      >
                        {s.userId}
                      </button>
                    </td>
                    <td className="py-3 px-3">
                      <PlanBadge planCode={s.planCode} />
                    </td>
                    <td className="py-3 px-3 font-mono text-[11px]">{s.source}</td>
                    <td className="py-3 px-3">
                      <StatusBadge status={s.status} />
                    </td>
                    <td className="py-3 px-3 font-mono text-[11px]">
                      {new Date(s.currentPeriodStart).toLocaleDateString()}
                    </td>
                    <td className="py-3 px-3 font-mono text-[11px]">
                      {new Date(s.currentPeriodEnd).toLocaleDateString()}
                    </td>
                    <td className="py-3 px-4 text-right space-x-2">
                      {s.status === 'ACTIVE' && (
                        <>
                          <button
                            type="button"
                            onClick={() =>
                              setSubAction({
                                type: 'extend',
                                subscriptionId: s.id,
                                days: 7,
                                title: 'Extend Subscription (+7 days)?',
                                desc: `Extends current period end for user ${s.userId} and records an audit event.`,
                              })
                            }
                            className="px-2.5 py-1 rounded bg-[#CDF22B] text-[#080908] font-bold cursor-pointer"
                          >
                            +7d
                          </button>
                          <button
                            type="button"
                            onClick={() =>
                              setSubAction({
                                type: 'revoke',
                                subscriptionId: s.id,
                                title: 'Revoke Active Subscription?',
                                desc: `Immediately revokes ${s.planCode} access and downgrades user ${s.userId} to FREE.`,
                              })
                            }
                            className="px-2.5 py-1 rounded bg-rose-600 text-white font-bold cursor-pointer"
                          >
                            Revoke
                          </button>
                        </>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {totalPages > 1 && (
            <div className="flex items-center justify-between px-4 py-3 border-t border-[#E5E0D5] dark:border-[#232621] text-xs">
              <span>
                Page {page + 1} of {totalPages}
              </span>
              <div className="flex gap-2">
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
                  disabled={page + 1 >= totalPages}
                  onClick={() => setPage((p) => p + 1)}
                  className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                >
                  Next
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <ConfirmActionModal
        open={Boolean(subAction)}
        title={subAction?.title || ''}
        description={subAction?.desc || ''}
        confirmLabel={subAction?.type === 'revoke' ? 'Revoke Subscription' : 'Extend Subscription'}
        destructive={subAction?.type === 'revoke'}
        requireReason={true}
        isPending={extendMutation.isPending || revokeMutation.isPending}
        onCancel={() => setSubAction(null)}
        onConfirm={(reason) => {
          if (!subAction) return
          if (subAction.type === 'extend') {
            extendMutation.mutate({ id: subAction.subscriptionId, days: subAction.days ?? 7, reason })
          } else {
            revokeMutation.mutate({ id: subAction.subscriptionId, reason })
          }
        }}
      />
    </AdminLayout>
  )
}
