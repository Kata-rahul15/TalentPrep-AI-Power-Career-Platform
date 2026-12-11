import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, Calendar, CheckCircle2, AlertTriangle, Shield } from 'lucide-react'
import BillingLayout from '../components/BillingLayout'
import { billingApi } from '../services/billingApi'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'

export default function BillingDashboardPage() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { showToast } = useAuth()
  const [confirmCancel, setConfirmCancel] = useState(false)

  const { data: overview, isLoading, error } = useQuery({
    queryKey: ['billing', 'overview'],
    queryFn: billingApi.getOverview,
  })

  const cancelMutation = useMutation({
    mutationFn: billingApi.cancelSubscription,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['billing'] })
      queryClient.invalidateQueries({ queryKey: ['interviews', 'setup'] })
      setConfirmCancel(false)
      showToast('Subscription cancelled. Plan reverted to Free.', 'success')
    },
    onError: (err) => {
      showToast(getErrorMessage(err), 'error')
    },
  })

  const resumeQuota = overview?.quotas?.find((q) => q.featureKey === 'RESUME_UPLOAD')
  const interviewQuota = overview?.quotas?.find((q) => q.featureKey === 'INTERVIEW_SESSION')

  return (
    <BillingLayout
      title="Billing & Subscription"
      subtitle="Manage your active plan, monthly quotas, and renewal window."
    >
      {isLoading ? (
        <div className="p-8 rounded-xl border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] text-sm text-[#383B36] dark:text-[#BDB9AF]">
          Loading billing overview...
        </div>
      ) : error ? (
        <div className="p-6 rounded-xl border border-red-300 bg-red-50 dark:bg-red-950/30 dark:border-red-900 text-sm text-red-700 dark:text-red-300">
          {getErrorMessage(error)}
        </div>
      ) : overview ? (
        <div className="space-y-6">
          {overview.testMode && (
            <div className="flex items-start gap-3 p-4 rounded-xl border border-amber-300 bg-amber-50 dark:bg-amber-950/25 dark:border-amber-800 text-xs text-amber-900 dark:text-amber-200">
              <AlertTriangle className="w-4 h-4 mt-0.5 flex-shrink-0" />
              <div>
                <p className="font-bold">Razorpay Test Mode Environment</p>
                <p className="mt-0.5">
                  Payments executed here run in Razorpay test mode with test credentials and do not charge real money.
                </p>
              </div>
            </div>
          )}

          <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
            <div className="lg:col-span-2 rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-6 space-y-5">
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                  <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-[11px] font-bold uppercase tracking-wider bg-[#CDF22B] text-[#080908]">
                    {overview.planCode.replace('_', ' ')}
                  </span>
                  <h2 className="mt-3 font-heading font-black text-2xl text-[#080908] dark:text-[#FAF8F3]">
                    {overview.planName} Plan
                  </h2>
                  <p className="text-xs text-[#383B36] dark:text-[#BDB9AF] mt-1">
                    Source: <span className="font-semibold">{overview.source}</span> · Status:{' '}
                    <span className="font-semibold text-emerald-700 dark:text-[#CDF22B]">
                      {overview.subscriptionStatus}
                    </span>
                  </p>
                </div>

                <button
                  type="button"
                  onClick={() => navigate('/billing/plans')}
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold hover:opacity-90 transition-opacity cursor-pointer"
                >
                  {overview.planCode === 'FREE' ? 'Upgrade Plan' : 'Change / Renew Plan'}
                  <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 pt-2 border-t border-[#E5E0D5] dark:border-[#232621] text-xs">
                <div className="flex items-center gap-2.5">
                  <Calendar className="w-4 h-4 text-[#383B36] dark:text-[#BDB9AF]" />
                  <div>
                    <p className="text-[#383B36] dark:text-[#BDB9AF]">Current Period</p>
                    <p className="font-semibold text-[#080908] dark:text-[#FAF8F3]">
                      {new Date(overview.currentPeriodStart).toLocaleDateString()} –{' '}
                      {overview.currentPeriodEnd
                        ? new Date(overview.currentPeriodEnd).toLocaleDateString()
                        : 'Rolling'}
                    </p>
                  </div>
                </div>
                <div className="flex items-center gap-2.5">
                  <Shield className="w-4 h-4 text-[#383B36] dark:text-[#BDB9AF]" />
                  <div>
                    <p className="text-[#383B36] dark:text-[#BDB9AF]">Renewal Policy</p>
                    <p className="font-semibold text-[#080908] dark:text-[#FAF8F3]">
                      30-day fixed access · Manual renewal
                    </p>
                  </div>
                </div>
              </div>

              {overview.planCode !== 'FREE' && overview.subscriptionStatus === 'ACTIVE' && (
                <div className="pt-3 border-t border-[#E5E0D5] dark:border-[#232621]">
                  {!confirmCancel ? (
                    <button
                      type="button"
                      onClick={() => setConfirmCancel(true)}
                      className="text-xs font-semibold text-red-600 dark:text-red-400 hover:underline cursor-pointer"
                    >
                      Cancel active subscription
                    </button>
                  ) : (
                    <div className="flex flex-wrap items-center gap-3 p-3 rounded-lg bg-red-50 dark:bg-red-950/30 border border-red-200 dark:border-red-900">
                      <span className="text-xs text-red-800 dark:text-red-200">
                        Cancel now and revert immediately to the Free plan?
                      </span>
                      <button
                        type="button"
                        disabled={cancelMutation.isPending}
                        onClick={() => cancelMutation.mutate()}
                        className="px-3 py-1.5 rounded bg-red-600 text-white text-xs font-bold cursor-pointer disabled:opacity-50"
                      >
                        {cancelMutation.isPending ? 'Cancelling...' : 'Confirm Cancel'}
                      </button>
                      <button
                        type="button"
                        onClick={() => setConfirmCancel(false)}
                        className="px-3 py-1.5 rounded border border-[#E5E0D5] dark:border-[#232621] text-xs font-semibold cursor-pointer"
                      >
                        Keep Plan
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>

            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-6 space-y-4">
              <h3 className="font-heading font-bold text-base text-[#080908] dark:text-[#FAF8F3]">
                Remaining Monthly Quotas
              </h3>
              {[
                { label: 'Resume Uploads', item: resumeQuota },
                { label: 'Interview Sessions', item: interviewQuota },
              ].map(({ label, item }) => (
                <div
                  key={label}
                  className="p-3.5 rounded-lg bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] space-y-2"
                >
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold text-[#080908] dark:text-[#FAF8F3]">{label}</span>
                    <span className="font-mono font-bold text-[#080908] dark:text-[#CDF22B]">
                      {item ? `${item.remaining} / ${item.limit} left` : '—'}
                    </span>
                  </div>
                  {item && (
                    <div className="w-full h-2 rounded-full bg-[#E5E0D5] dark:bg-[#232621] overflow-hidden">
                      <div
                        className="h-full bg-[#080908] dark:bg-[#CDF22B]"
                        style={{
                          width: `${Math.min(100, Math.round(((item.consumed + item.reserved) / Math.max(1, item.limit)) * 100))}%`,
                        }}
                      />
                    </div>
                  )}
                </div>
              ))}
              <div className="flex items-center gap-2 text-[11px] text-[#383B36] dark:text-[#BDB9AF] pt-1">
                <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600 dark:text-[#CDF22B]" />
                Failed internal jobs do not consume quota.
              </div>
            </div>
          </div>
        </div>
      ) : null}
    </BillingLayout>
  )
}
