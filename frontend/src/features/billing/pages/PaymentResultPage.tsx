import { useLocation, useNavigate } from 'react-router-dom'
import { CheckCircle2, Clock, XCircle } from 'lucide-react'
import BillingLayout from '../components/BillingLayout'
import type { PaymentVerificationDto } from '../types/billing.types'

export default function PaymentResultPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const result = (location.state as { result?: PaymentVerificationDto } | null)?.result

  const isSuccess = result?.status === 'SUCCEEDED'
  const isPending = result?.status === 'PENDING' || result?.status === 'PROCESSING'

  return (
    <BillingLayout title="Payment Result" subtitle="Server-verified Razorpay transaction outcome.">
      <div className="max-w-xl rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-6 space-y-5">
        {!result ? (
          <div className="space-y-4">
            <p className="text-sm text-[#383B36] dark:text-[#BDB9AF]">
              No active checkout session found. View your billing overview or payment history.
            </p>
            <button
              type="button"
              onClick={() => navigate('/billing')}
              className="px-4 py-2 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold cursor-pointer"
            >
              Go to Billing Overview
            </button>
          </div>
        ) : (
          <>
            <div className="flex items-center gap-3">
              {isSuccess ? (
                <CheckCircle2 className="w-8 h-8 text-emerald-600 dark:text-[#CDF22B]" />
              ) : isPending ? (
                <Clock className="w-8 h-8 text-amber-500" />
              ) : (
                <XCircle className="w-8 h-8 text-red-600" />
              )}
              <div>
                <h2 className="font-heading font-black text-xl text-[#080908] dark:text-[#FAF8F3]">
                  {isSuccess
                    ? 'Payment Confirmed'
                    : isPending
                      ? 'Verification In Progress'
                      : 'Payment Not Completed'}
                </h2>
                <p className="text-xs text-[#383B36] dark:text-[#BDB9AF]">{result.message}</p>
              </div>
            </div>

            <div className="p-4 rounded-lg bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] text-xs space-y-2">
              <div className="flex justify-between">
                <span className="text-[#383B36] dark:text-[#BDB9AF]">Order ID</span>
                <span className="font-mono font-semibold text-[#080908] dark:text-[#FAF8F3]">
                  {result.paymentOrderId}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-[#383B36] dark:text-[#BDB9AF]">Plan</span>
                <span className="font-bold text-[#080908] dark:text-[#FAF8F3]">{result.planCode}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-[#383B36] dark:text-[#BDB9AF]">Mode</span>
                <span className="font-mono font-semibold text-[#080908] dark:text-[#FAF8F3]">
                  {result.paymentMode}
                </span>
              </div>
              {result.subscriptionExpiresAt && (
                <div className="flex justify-between">
                  <span className="text-[#383B36] dark:text-[#BDB9AF]">Access Valid Until</span>
                  <span className="font-semibold text-[#080908] dark:text-[#FAF8F3]">
                    {new Date(result.subscriptionExpiresAt).toLocaleString()}
                  </span>
                </div>
              )}
            </div>

            <div className="flex flex-wrap gap-3">
              <button
                type="button"
                onClick={() => navigate('/billing')}
                className="px-4 py-2.5 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold cursor-pointer"
              >
                View Billing Dashboard
              </button>
              {!isSuccess && (
                <button
                  type="button"
                  onClick={() => navigate('/billing/plans')}
                  className="px-4 py-2.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] text-xs font-semibold cursor-pointer"
                >
                  Retry Payment
                </button>
              )}
            </div>
          </>
        )}
      </div>
    </BillingLayout>
  )
}
