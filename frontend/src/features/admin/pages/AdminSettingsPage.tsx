import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import { AdminErrorState, AdminSkeleton } from '../components/AdminUi'
import { billingApi, formatMinorCurrency } from '@/features/billing/services/billingApi'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PlanDto } from '@/features/billing/types/billing.types'

export default function AdminSettingsPage() {
  const queryClient = useQueryClient()
  const { showToast } = useAuth()

  const settingsQuery = useQuery({
    queryKey: ['admin', 'platform-settings'],
    queryFn: adminApi.getSettings,
  })

  const plansQuery = useQuery({
    queryKey: ['admin-billing', 'plans'],
    queryFn: billingApi.getAdminPlans,
  })

  const [draft, setDraft] = useState<{
    registrationEnabled?: boolean
    maintenanceMode?: boolean
    checkoutEnabled?: boolean
    aiCostAlertUsd?: string
  }>({})
  const [editingPlan, setEditingPlan] = useState<PlanDto | null>(null)

  const registrationEnabled =
    draft.registrationEnabled ?? (settingsQuery.data?.registrationEnabled !== 'false')
  const maintenanceMode =
    draft.maintenanceMode ?? (settingsQuery.data?.maintenanceMode === 'true')
  const checkoutEnabled =
    draft.checkoutEnabled ?? (settingsQuery.data?.checkoutEnabled !== 'false')
  const aiCostAlertUsd =
    draft.aiCostAlertUsd ?? (settingsQuery.data?.aiMonthlyCostAlertUsd || '100.00')

  const saveSettingsMutation = useMutation({
    mutationFn: () =>
      adminApi.updateSettings({
        registrationEnabled: String(registrationEnabled),
        maintenanceMode: String(maintenanceMode),
        checkoutEnabled: String(checkoutEnabled),
        aiMonthlyCostAlertUsd: aiCostAlertUsd,
      }),
    onSuccess: () => {
      setDraft({})
      queryClient.invalidateQueries({ queryKey: ['admin', 'platform-settings'] })
      showToast('Platform settings saved and audited.', 'success')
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
      showToast('Plan quota & pricing updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  return (
    <AdminLayout
      title="Admin Settings & Plan Quotas"
      subtitle="Configure persisted operational flags, AI cost alert thresholds, and FREE / PRO / PRO_PLUS plan quotas."
    >
      {settingsQuery.isLoading || plansQuery.isLoading ? (
        <AdminSkeleton />
      ) : settingsQuery.error ? (
        <AdminErrorState message={getErrorMessage(settingsQuery.error)} onRetry={() => settingsQuery.refetch()} />
      ) : (
        <div className="space-y-6">
          {/* Operational Platform Controls */}
          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-6 space-y-5">
            <h2 className="font-heading font-bold text-base">Platform Controls</h2>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
              <label className="flex items-center justify-between p-4 rounded-xl border border-[#E5E0D5] dark:border-[#232621] cursor-pointer">
                <div>
                  <p className="font-bold text-[#080908] dark:text-[#FAF8F3]">Public Registration</p>
                  <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                    Allow new users to sign up via /api/auth/register
                  </p>
                </div>
                <input
                  type="checkbox"
                  checked={registrationEnabled}
                  onChange={(e) => setDraft((d) => ({ ...d, registrationEnabled: e.target.checked }))}
                  className="w-4 h-4 accent-[#080908]"
                />
              </label>

              <label className="flex items-center justify-between p-4 rounded-xl border border-[#E5E0D5] dark:border-[#232621] cursor-pointer">
                <div>
                  <p className="font-bold text-[#080908] dark:text-[#FAF8F3]">Paid Checkout Enabled</p>
                  <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                    Enable Razorpay subscription purchases for users
                  </p>
                </div>
                <input
                  type="checkbox"
                  checked={checkoutEnabled}
                  onChange={(e) => setDraft((d) => ({ ...d, checkoutEnabled: e.target.checked }))}
                  className="w-4 h-4 accent-[#080908]"
                />
              </label>

              <label className="flex items-center justify-between p-4 rounded-xl border border-[#E5E0D5] dark:border-[#232621] cursor-pointer">
                <div>
                  <p className="font-bold text-[#080908] dark:text-[#FAF8F3]">Maintenance Mode</p>
                  <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                    Persist maintenance state flag for platform operations
                  </p>
                </div>
                <input
                  type="checkbox"
                  checked={maintenanceMode}
                  onChange={(e) => setDraft((d) => ({ ...d, maintenanceMode: e.target.checked }))}
                  className="w-4 h-4 accent-[#080908]"
                />
              </label>

              <div className="p-4 rounded-xl border border-[#E5E0D5] dark:border-[#232621] space-y-1.5">
                <label className="block font-bold text-[#080908] dark:text-[#FAF8F3]">
                  Monthly AI Spend Alert Threshold (USD)
                </label>
                <input
                  type="number"
                  min={0}
                  step="0.01"
                  value={aiCostAlertUsd}
                  onChange={(e) => setDraft((d) => ({ ...d, aiCostAlertUsd: e.target.value }))}
                  className="w-full px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent font-mono"
                />
              </div>
            </div>

            <button
              type="button"
              disabled={saveSettingsMutation.isPending}
              onClick={() => saveSettingsMutation.mutate()}
              className="px-5 py-2.5 rounded-xl bg-[#CDF22B] hover:bg-[#BCE01E] text-[#080908] text-xs font-bold cursor-pointer disabled:opacity-50"
            >
              {saveSettingsMutation.isPending ? 'Saving...' : 'Save Platform Settings'}
            </button>
          </div>

          {/* Plan Quotas */}
          <div className="space-y-4">
            <h2 className="font-heading font-bold text-base">Subscription Plans & Monthly Quotas</h2>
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
                  <div className="font-mono text-[11px] bg-[#FAF8F3] dark:bg-[#181A16] p-3 rounded-lg space-y-1">
                    <div>Resumes: {String(p.featureLimits?.resumeUploadsPerMonth ?? 0)} / mo</div>
                    <div>Interviews: {String(p.featureLimits?.interviewSessionsPerMonth ?? 0)} / mo</div>
                    <div>Agent Msgs: {String(p.featureLimits?.aiAgentMessagesPerMonth ?? 0)} / mo</div>
                    <div>Job Matches: {String(p.featureLimits?.jobMatchesPerMonth ?? 0)} / mo</div>
                  </div>
                  <button
                    type="button"
                    onClick={() => setEditingPlan({ ...p, featureLimits: { ...p.featureLimits } })}
                    className="px-3.5 py-2 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] font-bold cursor-pointer"
                  >
                    Edit Plan Quotas
                  </button>
                </div>
              ))}
            </div>

            {editingPlan && (
              <div className="rounded-xl border border-[#080908] dark:border-[#CDF22B] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4 text-xs">
                <h3 className="font-heading font-bold text-sm">Editing {editingPlan.planCode}</h3>
                <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
                  <label className="space-y-1">
                    <span>Price (minor paise)</span>
                    <input
                      type="number"
                      value={editingPlan.amountMinor}
                      onChange={(e) => setEditingPlan({ ...editingPlan, amountMinor: Number(e.target.value) })}
                      className="w-full px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                    />
                  </label>
                  <label className="space-y-1">
                    <span>Duration (days)</span>
                    <input
                      type="number"
                      value={editingPlan.durationDays}
                      onChange={(e) => setEditingPlan({ ...editingPlan, durationDays: Number(e.target.value) })}
                      className="w-full px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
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
                      className="w-full px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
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
                      className="w-full px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
                    />
                  </label>
                </div>
                <div className="flex gap-2">
                  <button
                    type="button"
                    disabled={updatePlanMutation.isPending}
                    onClick={() => updatePlanMutation.mutate(editingPlan)}
                    className="px-4 py-2 rounded-lg bg-[#CDF22B] text-[#080908] font-bold cursor-pointer"
                  >
                    {updatePlanMutation.isPending ? 'Saving...' : 'Save Plan'}
                  </button>
                  <button
                    type="button"
                    onClick={() => setEditingPlan(null)}
                    className="px-4 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] font-semibold cursor-pointer"
                  >
                    Cancel
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      )}
    </AdminLayout>
  )
}
