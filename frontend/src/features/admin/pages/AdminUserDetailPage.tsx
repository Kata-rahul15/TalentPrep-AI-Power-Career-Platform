import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate, useParams } from 'react-router-dom'
import { ArrowLeft } from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import {
  AdminErrorState,
  AdminSkeleton,
  AdminStatCard,
  PlanBadge,
  RoleBadge,
  StatusBadge,
} from '../components/AdminUi'
import ConfirmActionModal from '../components/ConfirmActionModal'
import { formatMinorCurrency } from '@/features/billing/services/billingApi'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PlanCode, SubscriptionSource } from '@/features/billing/types/billing.types'
import type { UserStatusAction } from '../types/admin.types'

export default function AdminUserDetailPage() {
  const { userId = '' } = useParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { user: currentAdmin, showToast } = useAuth()

  const [confirmState, setConfirmState] = useState<{
    kind: 'status' | 'role' | 'grant'
    action?: UserStatusAction
    role?: 'ROLE_USER' | 'ROLE_ADMIN'
    title: string
    desc: string
    destructive?: boolean
  } | null>(null)

  const [grantPlan, setGrantPlan] = useState<PlanCode>('PRO')
  const [grantDays, setGrantDays] = useState(30)
  const [grantSource, setGrantSource] = useState<SubscriptionSource>('ADMIN_GRANTED')

  const authDetailQuery = useQuery({
    queryKey: ['admin', 'user-auth-detail', userId],
    queryFn: () => adminApi.getAuthUserDetail(userId),
    enabled: Boolean(userId),
  })

  const billingDetailQuery = useQuery({
    queryKey: ['admin', 'user-billing-detail', userId],
    queryFn: () => adminApi.getUserBillingDetail(userId),
    enabled: Boolean(userId),
  })

  const statusMutation = useMutation({
    mutationFn: ({ action, reason }: { action: UserStatusAction; reason: string }) =>
      adminApi.updateUserStatus(userId, action, reason),
    onSuccess: () => {
      setConfirmState(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Account status updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const roleMutation = useMutation({
    mutationFn: ({ role, reason }: { role: 'ROLE_USER' | 'ROLE_ADMIN'; reason: string }) =>
      adminApi.updateUserRole(userId, role, reason),
    onSuccess: () => {
      setConfirmState(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('User role updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const grantMutation = useMutation({
    mutationFn: (reason: string) =>
      adminApi.billing.grantSubscription({
        userId,
        planCode: grantPlan,
        durationDays: grantDays,
        source: grantSource,
        reason,
      }),
    onSuccess: () => {
      setConfirmState(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Subscription entitlement granted.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const authUser = authDetailQuery.data
  const billing = billingDetailQuery.data
  const isSelf = Boolean(authUser && currentAdmin?.email === authUser.email)

  return (
    <AdminLayout
      title={authUser ? authUser.username : 'User Profile'}
      subtitle={authUser ? `${authUser.email} · ${authUser.userId}` : 'Inspecting user account, quotas, AI spend, and activity'}
      actions={
        <button
          type="button"
          onClick={() => navigate('/admin/users')}
          className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] text-xs font-semibold cursor-pointer"
        >
          <ArrowLeft className="w-3.5 h-3.5" />
          Back to Users
        </button>
      }
    >
      {authDetailQuery.isLoading || billingDetailQuery.isLoading ? (
        <AdminSkeleton rows={5} />
      ) : authDetailQuery.error ? (
        <AdminErrorState message={getErrorMessage(authDetailQuery.error)} onRetry={() => authDetailQuery.refetch()} />
      ) : (
        authUser && (
          <div className="space-y-6">
            {/* Profile & Account Controls */}
            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
              <div className="space-y-2">
                <div className="flex flex-wrap items-center gap-2">
                  <RoleBadge role={authUser.role} />
                  <StatusBadge status={authUser.status} />
                  <PlanBadge planCode={billing?.overview?.planCode || authUser.planCode} />
                  <span className="text-[11px] font-mono text-[#484B46] dark:text-[#9B9E94]">
                    Provider: {authUser.provider} · Verified: {authUser.isAccountVerified ? 'Yes' : 'No'}
                  </span>
                </div>
                <div className="text-xs text-[#383B36] dark:text-[#BDB9AF] flex flex-wrap gap-4">
                  <span>Created: {new Date(authUser.createdAt).toLocaleString()}</span>
                  <span>
                    Last Login: {authUser.lastLoginAt ? new Date(authUser.lastLoginAt).toLocaleString() : 'Never recorded'}
                  </span>
                </div>
                {authUser.statusReason && (
                  <p className="text-xs text-amber-700 dark:text-amber-300">
                    Status note: {authUser.statusReason}
                  </p>
                )}
              </div>

              {!isSelf && (
                <div className="flex flex-wrap gap-2 text-xs">
                  {authUser.status === 'ACTIVE' ? (
                    <>
                      <button
                        type="button"
                        onClick={() =>
                          setConfirmState({
                            kind: 'status',
                            action: 'SUSPEND',
                            title: 'Suspend User Account?',
                            desc: 'Suspends access and revokes active tokens until reactivated.',
                            destructive: true,
                          })
                        }
                        className="px-3 py-1.5 rounded-lg bg-amber-500/15 text-amber-800 dark:text-amber-300 font-bold cursor-pointer"
                      >
                        Suspend
                      </button>
                      <button
                        type="button"
                        onClick={() =>
                          setConfirmState({
                            kind: 'status',
                            action: 'BLOCK',
                            title: 'Block User Account?',
                            desc: 'Blocks login and immediately rejects active tokens via Redis.',
                            destructive: true,
                          })
                        }
                        className="px-3 py-1.5 rounded-lg bg-rose-600 text-white font-bold cursor-pointer"
                      >
                        Block User
                      </button>
                    </>
                  ) : (
                    <button
                      type="button"
                      onClick={() =>
                        setConfirmState({
                          kind: 'status',
                          action: authUser.status === 'DELETED' ? 'RESTORE' : 'UNBLOCK',
                          title: 'Restore Active Access?',
                          desc: 'Restores account to ACTIVE status.',
                        })
                      }
                      className="px-3 py-1.5 rounded-lg bg-emerald-600 text-white font-bold cursor-pointer"
                    >
                      Restore Active
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() =>
                      setConfirmState({
                        kind: 'role',
                        role: authUser.role?.includes('ADMIN') ? 'ROLE_USER' : 'ROLE_ADMIN',
                        title: authUser.role?.includes('ADMIN') ? 'Revoke Admin Role?' : 'Grant Admin Role?',
                        desc: 'Updates user RBAC privileges and logs an audit event.',
                        destructive: authUser.role?.includes('ADMIN'),
                      })
                    }
                    className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] font-semibold cursor-pointer"
                  >
                    {authUser.role?.includes('ADMIN') ? 'Demote to USER' : 'Promote to ADMIN'}
                  </button>
                </div>
              )}
            </div>

            {/* KPI Strip */}
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <AdminStatCard
                label="AI Tokens Consumed"
                value={(billing?.aiUsageSummary?.totalTokens ?? 0).toLocaleString()}
                subvalue={`${billing?.aiUsageSummary?.requests ?? 0} requests · $${Number(billing?.aiUsageSummary?.costUsd ?? 0).toFixed(5)}`}
              />
              <AdminStatCard
                label="Resume Activity"
                value={billing?.resumeSummary?.available ? (billing.resumeSummary.resumeCount ?? 0) : 'N/A'}
                subvalue={
                  billing?.resumeSummary?.available
                    ? `ATS: ${billing.resumeSummary.latestAtsScore ?? '—'} · Matches: ${billing.resumeSummary.jobMatchCount ?? 0} · Agent msgs: ${billing.resumeSummary.agentMessageCount ?? 0}`
                    : 'Resume service offline'
                }
              />
              <AdminStatCard
                label="Interview Activity"
                value={billing?.interviewSummary?.available ? (billing.interviewSummary.totalSessions ?? 0) : 'N/A'}
                subvalue={
                  billing?.interviewSummary?.available
                    ? `Completed: ${billing.interviewSummary.completedSessions ?? 0} · Avg Score: ${billing.interviewSummary.averageScore ?? '—'}`
                    : 'Interview service offline'
                }
              />
              <AdminStatCard
                label="Subscription Expiry"
                value={
                  billing?.overview?.currentPeriodEnd
                    ? new Date(billing.overview.currentPeriodEnd).toLocaleDateString()
                    : 'N/A'
                }
                subvalue={`Source: ${billing?.overview?.source ?? 'FREE_DEFAULT'}`}
              />
            </div>

            {/* Quotas & Grant Plan */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3">
                <h3 className="font-heading font-bold text-sm">Monthly Quota Consumption</h3>
                {(billing?.overview?.quotas ?? []).map((q) => (
                  <div key={q.featureKey} className="space-y-1 text-xs">
                    <div className="flex justify-between">
                      <span className="font-mono font-semibold">{q.featureKey}</span>
                      <span className="font-mono">
                        {q.consumed} consumed / {q.reserved} reserved / {q.limit} limit
                      </span>
                    </div>
                    <div className="h-2 rounded-full bg-[#F2EFE9] dark:bg-[#1A1C18] overflow-hidden">
                      <div
                        className="h-full bg-[#CDF22B]"
                        style={{
                          width: `${Math.min(100, q.limit > 0 ? Math.round(((q.consumed + q.reserved) / q.limit) * 100) : 0)}%`,
                        }}
                      />
                    </div>
                  </div>
                ))}
              </div>

              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 text-xs">
                <h3 className="font-heading font-bold text-sm">Grant or Change Subscription Plan</h3>
                <div className="grid grid-cols-3 gap-2">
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
                </div>
                <button
                  type="button"
                  onClick={() =>
                    setConfirmState({
                      kind: 'grant',
                      title: `Grant ${grantPlan} for ${grantDays} days?`,
                      desc: 'Updates user subscription entitlement via Payment-Service billing rules and syncs Auth-Service.',
                    })
                  }
                  className="px-4 py-2 rounded-lg bg-[#CDF22B] text-[#080908] font-bold cursor-pointer"
                >
                  Apply Subscription Plan
                </button>
              </div>
            </div>

            {/* Payment & AI Ledger */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
                <h3 className="font-heading font-bold text-sm">Payment History</h3>
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-[#E5E0D5] dark:border-[#232621]">
                    <tr>
                      <th className="py-2 pr-2">Date</th>
                      <th className="py-2 pr-2">Amount</th>
                      <th className="py-2 pr-2">Mode</th>
                      <th className="py-2">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                    {(billing?.transactions ?? []).map((tx) => (
                      <tr key={tx.transactionId}>
                        <td className="py-2 pr-2">{new Date(tx.createdAt).toLocaleDateString()}</td>
                        <td className="py-2 pr-2 font-mono font-bold">
                          {formatMinorCurrency(tx.amountMinor, tx.currency)}
                        </td>
                        <td className="py-2 pr-2 font-mono">{tx.paymentMode}</td>
                        <td className="py-2">
                          <StatusBadge status={tx.status} />
                        </td>
                      </tr>
                    ))}
                    {!(billing?.transactions ?? []).length && (
                      <tr>
                        <td colSpan={4} className="py-4 text-[#484B46] dark:text-[#9B9E94]">
                          No transactions recorded.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-3 overflow-x-auto">
                <h3 className="font-heading font-bold text-sm">Audit Events (Auth & Billing)</h3>
                <div className="divide-y divide-[#E5E0D5] dark:divide-[#232621] text-xs">
                  {(authUser.auditLogs ?? []).map((a) => (
                    <div key={`auth-${a.id}`} className="py-2 flex justify-between gap-2">
                      <div>
                        <p className="font-mono font-bold">{a.action}</p>
                        <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                          {a.reason} · by {a.adminEmail}
                        </p>
                      </div>
                      <StatusBadge status={a.result} />
                    </div>
                  ))}
                  {(billing?.auditLogs ?? []).map((b) => (
                    <div key={`bill-${b.id}`} className="py-2 flex justify-between gap-2">
                      <div>
                        <p className="font-mono font-bold">{b.action}</p>
                        <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                          {b.reason} · by {b.adminEmail || b.adminUserId}
                        </p>
                      </div>
                      <span className="text-[11px] font-mono">
                        {new Date(b.createdAt).toLocaleDateString()}
                      </span>
                    </div>
                  ))}
                  {!(authUser.auditLogs ?? []).length && !(billing?.auditLogs ?? []).length && (
                    <p className="py-4 text-[#484B46] dark:text-[#9B9E94]">No audit events recorded for this user.</p>
                  )}
                </div>
              </div>
            </div>
          </div>
        )
      )}

      <ConfirmActionModal
        open={Boolean(confirmState)}
        title={confirmState?.title || ''}
        description={confirmState?.desc || ''}
        confirmLabel="Confirm"
        destructive={confirmState?.destructive}
        requireReason={true}
        isPending={statusMutation.isPending || roleMutation.isPending || grantMutation.isPending}
        onCancel={() => setConfirmState(null)}
        onConfirm={(reason) => {
          if (!confirmState) return
          if (confirmState.kind === 'status' && confirmState.action) {
            statusMutation.mutate({ action: confirmState.action, reason })
          } else if (confirmState.kind === 'role' && confirmState.role) {
            roleMutation.mutate({ role: confirmState.role, reason })
          } else if (confirmState.kind === 'grant') {
            grantMutation.mutate(reason)
          }
        }}
      />
    </AdminLayout>
  )
}
