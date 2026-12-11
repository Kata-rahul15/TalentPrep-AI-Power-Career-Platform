import { useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, Info, Loader2, ShieldCheck } from 'lucide-react'
import BillingLayout from '../components/BillingLayout'
import { billingApi, formatMinorCurrency } from '../services/billingApi'
import { loadRazorpayCheckoutScript } from '../utils/razorpayLoader'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PlanCode, PlanDto } from '../types/billing.types'

type CheckoutStage =
  | 'idle'
  | 'creating_order'
  | 'checkout_open'
  | 'verifying'
  | 'failed'
  | 'cancelled'

export default function PlansPricingPage() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { user, showToast } = useAuth()
  const [stage, setStage] = useState<CheckoutStage>('idle')
  const [activePlan, setActivePlan] = useState<PlanCode | null>(null)
  const [stageError, setStageError] = useState<string | null>(null)
  const checkoutLockRef = useRef(false)
  const attemptKeyRef = useRef<{ planCode: PlanCode; key: string } | null>(null)

  const { data: plans = [], isLoading } = useQuery({
    queryKey: ['billing', 'plans'],
    queryFn: billingApi.getPlans,
  })

  const { data: config } = useQuery({
    queryKey: ['billing', 'config'],
    queryFn: billingApi.getConfig,
  })

  const { data: overview } = useQuery({
    queryKey: ['billing', 'overview'],
    queryFn: billingApi.getOverview,
  })

  const handleCheckout = async (plan: PlanDto) => {
    if (
      checkoutLockRef.current ||
      stage === 'creating_order' ||
      stage === 'checkout_open' ||
      stage === 'verifying'
    ) {
      return
    }
    if (plan.planCode === 'FREE' || plan.amountMinor <= 0) return

    checkoutLockRef.current = true
    setActivePlan(plan.planCode)
    setStageError(null)
    setStage('creating_order')

    const idempotencyKey =
      attemptKeyRef.current && attemptKeyRef.current.planCode === plan.planCode
        ? attemptKeyRef.current.key
        : `web-${plan.planCode}-${crypto.randomUUID()}`
    attemptKeyRef.current = { planCode: plan.planCode, key: idempotencyKey }

    try {
      const order = await billingApi.createOrder(plan.planCode, idempotencyKey)

      if (order.provider === 'DUMMY') {
        setStage('verifying')
        const result = await billingApi.verifyPayment({
          paymentOrderId: order.paymentOrderId,
          provider: 'DUMMY',
          providerOrderId: order.providerOrderId,
          providerPaymentId: `pay_${order.providerOrderId}`,
          signature: 'valid_sig',
        })
        attemptKeyRef.current = null
        checkoutLockRef.current = false
        await queryClient.invalidateQueries({ queryKey: ['billing'] })
        await queryClient.invalidateQueries({ queryKey: ['interviews', 'setup'] })
        navigate('/billing/result', { state: { result } })
        return
      }

      const loaded = await loadRazorpayCheckoutScript()
      if (!loaded || !window.Razorpay) {
        checkoutLockRef.current = false
        setStage('failed')
        setStageError('Could not load Razorpay Checkout script. Please check your network and retry.')
        return
      }

      setStage('checkout_open')
      const rzp = new window.Razorpay({
        key: order.checkout.keyId || config?.razorpayKeyId,
        amount: order.amountMinor,
        currency: order.currency,
        name: 'TalentPrep',
        description: `${plan.name} Plan (${plan.durationDays} days)`,
        order_id: order.providerOrderId,
        prefill: {
          name: user?.username || '',
          email: user?.email || '',
        },
        theme: { color: '#080908' },
        modal: {
          ondismiss: async () => {
            try {
              const updatedOrder = await billingApi.cancelOrder(
                order.paymentOrderId,
                'Checkout window closed by user before completing payment.'
              )
              await queryClient.invalidateQueries({ queryKey: ['billing'] })
              await queryClient.invalidateQueries({ queryKey: ['interviews', 'setup'] })
              if (updatedOrder.status === 'SUCCEEDED') {
                attemptKeyRef.current = null
                setStage('idle')
                showToast('Payment captured successfully! Your subscription is active.', 'success')
                navigate('/billing/history')
                return
              }
              if (updatedOrder.status === 'PENDING' || updatedOrder.status === 'PROCESSING') {
                attemptKeyRef.current = null
                setStage('idle')
                setStageError(
                  'Payment outcome is still pending confirmation. Check Payment History shortly.'
                )
                return
              }
              attemptKeyRef.current = null
              if (updatedOrder.status === 'FAILED') {
                setStage('failed')
                setStageError('Payment attempt failed. You can start a fresh checkout anytime.')
              } else {
                setStage('cancelled')
                setStageError('Checkout was cancelled. Payment status recorded as CANCELLED.')
              }
            } catch {
              await queryClient.invalidateQueries({ queryKey: ['billing'] })
              setStage('cancelled')
              setStageError('Checkout window was closed before completing payment.')
            } finally {
              checkoutLockRef.current = false
            }
          },
        },
        handler: async (response: Record<string, string>) => {
          setStage('verifying')
          try {
            const verification = await billingApi.verifyPayment({
              paymentOrderId: order.paymentOrderId,
              provider: 'RAZORPAY',
              providerOrderId: response.razorpay_order_id || order.providerOrderId,
              providerPaymentId: response.razorpay_payment_id,
              signature: response.razorpay_signature,
            })
            attemptKeyRef.current = null
            await queryClient.invalidateQueries({ queryKey: ['billing'] })
            await queryClient.invalidateQueries({ queryKey: ['interviews', 'setup'] })
            navigate('/billing/result', { state: { result: verification } })
          } catch (verifyErr) {
            const msg = getErrorMessage(verifyErr)
            setStage('failed')
            setStageError(msg)
            showToast(msg, 'error')
          } finally {
            checkoutLockRef.current = false
          }
        },
      })

      rzp.on('payment.failed', (failureResp: Record<string, unknown>) => {
        const errObj = failureResp?.error as Record<string, string> | undefined
        attemptKeyRef.current = null
        checkoutLockRef.current = false
        void queryClient.invalidateQueries({ queryKey: ['billing', 'history'] })
        setStage('failed')
        setStageError(errObj?.description || 'Razorpay payment failed. You can safely retry.')
      })

      rzp.open()
    } catch (err) {
      checkoutLockRef.current = false
      const msg = getErrorMessage(err)
      setStage('failed')
      setStageError(msg)
      showToast(msg, 'error')
    }
  }

  const busy = stage === 'creating_order' || stage === 'checkout_open' || stage === 'verifying'

  return (
    <BillingLayout
      title="Plans & Pricing"
      subtitle="30-day fixed-term plans powered by Razorpay. No hidden auto-renewals."
    >
      {config?.testMode && (
        <div className="flex items-start gap-3 p-4 rounded-xl border border-[#080908]/20 dark:border-[#CDF22B]/30 bg-[#FAF8F3] dark:bg-[#181A16] text-xs text-[#2C2E2B] dark:text-[#E2DFD7]">
          <Info className="w-4 h-4 mt-0.5 flex-shrink-0 text-[#080908] dark:text-[#CDF22B]" />
          <div>
            <p className="font-bold text-[#080908] dark:text-[#FAF8F3]">
              Public Razorpay Test Mode Active
            </p>
            <p className="mt-0.5">{config.publicTestingNotice}</p>
            <p className="mt-1 text-[11px] opacity-80">
              Test UPI examples: <code className="font-mono">success@razorpay</code> (capture) or{' '}
              <code className="font-mono">failure@razorpay</code> (failed payment).
            </p>
          </div>
        </div>
      )}

      {stageError && (
        <div
          className={`p-4 rounded-xl border text-xs flex flex-wrap items-center justify-between gap-4 ${
            stage === 'cancelled'
              ? 'border-[#080908]/15 dark:border-[#2C2E2B] bg-[#FAF8F3] dark:bg-[#181A16] text-[#383B36] dark:text-[#D8D5CB]'
              : 'border-red-300 dark:border-red-900 bg-red-50 dark:bg-red-950/30 text-red-700 dark:text-red-300'
          }`}
        >
          <span>{stageError}</span>
          <div className="flex items-center gap-2">
            <Link
              to="/billing/history"
              className="px-3 py-1 rounded border border-current font-semibold hover:opacity-80"
            >
              View Payment History
            </Link>
            <button
              type="button"
              onClick={() => {
                setStage('idle')
                setStageError(null)
              }}
              className="px-3 py-1 rounded border border-current font-semibold cursor-pointer"
            >
              Dismiss
            </button>
          </div>
        </div>
      )}

      {isLoading ? (
        <div className="p-8 text-sm text-[#383B36] dark:text-[#BDB9AF]">Loading plans...</div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-3 gap-6">
          {plans.map((plan) => {
            const isCurrent = overview?.planCode === plan.planCode && overview?.subscriptionStatus === 'ACTIVE'
            const isProPlus = plan.planCode === 'PRO_PLUS'
            const resumeCap = plan.featureLimits?.resumeUploadsPerMonth ?? 0
            const interviewCap = plan.featureLimits?.interviewSessionsPerMonth ?? 0
            const isSubmittingThis = busy && activePlan === plan.planCode

            return (
              <div
                key={plan.id}
                className={`rounded-xl p-6 flex flex-col justify-between border transition-colors ${
                  isProPlus
                    ? 'border-[#080908] dark:border-[#CDF22B] bg-[#FFFFFF] dark:bg-[#121311] shadow-sm'
                    : 'border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]'
                }`}
              >
                <div className="space-y-4">
                  <div className="flex items-center justify-between">
                    <h2 className="font-heading font-black text-xl text-[#080908] dark:text-[#FAF8F3]">
                      {plan.name}
                    </h2>
                    {isCurrent && (
                      <span className="px-2 py-0.5 rounded text-[10px] font-bold uppercase bg-[#CDF22B] text-[#080908]">
                        Current
                      </span>
                    )}
                  </div>

                  <div>
                    <span className="font-mono font-black text-3xl text-[#080908] dark:text-[#FAF8F3]">
                      {plan.amountMinor === 0 ? 'Free' : formatMinorCurrency(plan.amountMinor, plan.currency)}
                    </span>
                    {plan.amountMinor > 0 && (
                      <span className="text-xs text-[#383B36] dark:text-[#BDB9AF] ml-1.5">
                        / {plan.durationDays} days
                      </span>
                    )}
                  </div>

                  <p className="text-xs text-[#383B36] dark:text-[#BDB9AF] leading-relaxed">
                    {plan.description}
                  </p>

                  <ul className="space-y-2.5 pt-3 border-t border-[#E5E0D5] dark:border-[#232621] text-xs text-[#080908] dark:text-[#FAF8F3]">
                    <li className="flex items-center gap-2">
                      <Check className="w-4 h-4 text-emerald-600 dark:text-[#CDF22B] flex-shrink-0" />
                      <span>
                        <strong>{String(resumeCap)}</strong> resume uploads / month
                      </span>
                    </li>
                    <li className="flex items-center gap-2">
                      <Check className="w-4 h-4 text-emerald-600 dark:text-[#CDF22B] flex-shrink-0" />
                      <span>
                        <strong>{String(interviewCap)}</strong> interview sessions / month
                      </span>
                    </li>
                    <li className="flex items-center gap-2">
                      <Check className="w-4 h-4 text-emerald-600 dark:text-[#CDF22B] flex-shrink-0" />
                      <span>
                        {plan.featureLimits?.premiumResumeFeatures
                          ? 'Premium Resume & Career Agent'
                          : 'Standard Resume ATS tools'}
                      </span>
                    </li>
                    <li className="flex items-center gap-2">
                      <Check className="w-4 h-4 text-emerald-600 dark:text-[#CDF22B] flex-shrink-0" />
                      <span>
                        {plan.featureLimits?.premiumInterviewFeatures
                          ? 'Premium Multi-Round AI Interview'
                          : 'Starter AI Interview rounds'}
                      </span>
                    </li>
                  </ul>
                </div>

                <div className="pt-6">
                  {plan.planCode === 'FREE' ? (
                    <div className="w-full py-2.5 px-4 rounded-lg text-center text-xs font-semibold border border-[#E5E0D5] dark:border-[#232621] text-[#383B36] dark:text-[#BDB9AF]">
                      Included by default
                    </div>
                  ) : (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => handleCheckout(plan)}
                      className="w-full inline-flex items-center justify-center gap-2 py-2.5 px-4 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold hover:opacity-90 disabled:opacity-50 cursor-pointer transition-opacity"
                    >
                      {isSubmittingThis ? (
                        <>
                          <Loader2 className="w-4 h-4 animate-spin" />
                          {stage === 'creating_order'
                            ? 'Creating order...'
                            : stage === 'verifying'
                              ? 'Verifying payment...'
                              : 'Checkout open...'}
                        </>
                      ) : (
                        <>
                          <ShieldCheck className="w-4 h-4" />
                          {isCurrent ? 'Renew 30 Days' : `Choose ${plan.name}`}
                        </>
                      )}
                    </button>
                  )}
                </div>
              </div>
            )
          })}
        </div>
      )}
    </BillingLayout>
  )
}
