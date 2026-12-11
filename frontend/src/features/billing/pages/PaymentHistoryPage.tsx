import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw } from 'lucide-react'
import BillingLayout from '../components/BillingLayout'
import { billingApi, formatMinorCurrency } from '../services/billingApi'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { PaymentStatus } from '../types/billing.types'

function getStatusBadgeMeta(status: PaymentStatus): { label: string; className: string } {
  switch (status) {
    case 'SUCCEEDED':
      return {
        label: 'SUCCESS',
        className: 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-400 border-emerald-500/30',
      }
    case 'PENDING':
    case 'PROCESSING':
    case 'CREATED':
      return {
        label: status === 'CREATED' ? 'PENDING' : status,
        className: 'bg-amber-500/12 text-amber-700 dark:text-amber-400 border-amber-500/30',
      }
    case 'FAILED':
      return {
        label: 'FAILED',
        className: 'bg-rose-500/12 text-rose-700 dark:text-rose-400 border-rose-500/30',
      }
    case 'CANCELLED':
    default:
      return {
        label: 'CANCELLED',
        className: 'bg-slate-500/12 text-slate-600 dark:text-slate-300 border-slate-500/30',
      }
  }
}

export default function PaymentHistoryPage() {
  const [page, setPage] = useState(0)
  const queryClient = useQueryClient()
  const { showToast } = useAuth()

  const { data, isLoading, isFetching, refetch } = useQuery({
    queryKey: ['billing', 'history', page],
    queryFn: () => billingApi.getHistory(page, 15),
    refetchOnMount: 'always',
  })

  const reconcileMutation = useMutation({
    mutationFn: (paymentOrderId: string) => billingApi.reconcileOrder(paymentOrderId),
    onSuccess: (updated) => {
      queryClient.invalidateQueries({ queryKey: ['billing'] })
      if (updated.status === 'SUCCEEDED') {
        showToast('Payment confirmed and subscription activated.', 'success')
      } else {
        showToast(`Status verified: ${updated.status}`, 'success')
      }
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  return (
    <BillingLayout
      title="Payment History"
      subtitle="Your Razorpay orders, captures, failures, cancellations, and refunds."
    >
      <div className="flex items-center justify-end">
        <button
          type="button"
          onClick={() => void refetch()}
          disabled={isFetching}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] text-xs font-semibold text-[#080908] dark:text-[#FAF8F3] hover:opacity-80 disabled:opacity-50 cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${isFetching ? 'animate-spin' : ''}`} />
          Refresh
        </button>
      </div>

      <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden">
        {isLoading ? (
          <div className="p-6 text-sm text-[#383B36] dark:text-[#BDB9AF]">Loading payment history...</div>
        ) : !data?.content?.length ? (
          <div className="p-8 text-center text-sm text-[#383B36] dark:text-[#BDB9AF]">
            No payment transactions recorded yet.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621] text-[#383B36] dark:text-[#BDB9AF]">
                <tr>
                  <th className="px-4 py-3 font-bold">Date</th>
                  <th className="px-4 py-3 font-bold">Provider / Reference</th>
                  <th className="px-4 py-3 font-bold">Amount</th>
                  <th className="px-4 py-3 font-bold">Mode</th>
                  <th className="px-4 py-3 font-bold">Status</th>
                  <th className="px-4 py-3 font-bold">Refund</th>
                  <th className="px-4 py-3 font-bold text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {data.content.map((tx) => {
                  const badge = getStatusBadgeMeta(tx.status)
                  const canReconcile =
                    tx.status === 'PENDING' || tx.status === 'PROCESSING' || tx.status === 'CREATED'
                  return (
                    <tr key={tx.transactionId}>
                      <td className="px-4 py-3 text-[#080908] dark:text-[#FAF8F3]">
                        {new Date(tx.createdAt).toLocaleString()}
                      </td>
                      <td className="px-4 py-3 font-mono text-[#383B36] dark:text-[#D8D5CB]">
                        <div>{tx.provider} · {tx.providerPaymentId || tx.providerOrderId || '—'}</div>
                        {tx.failureMessage && tx.status !== 'SUCCEEDED' && (
                          <div className="font-sans text-[11px] text-[#6B6E68] dark:text-[#9B9E94] mt-0.5">
                            {tx.failureMessage}
                          </div>
                        )}
                      </td>
                      <td className="px-4 py-3 font-mono font-bold text-[#080908] dark:text-[#FAF8F3]">
                        {formatMinorCurrency(tx.amountMinor, tx.currency)}
                      </td>
                      <td className="px-4 py-3">
                        <span className="px-2 py-0.5 rounded bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] font-mono text-[11px]">
                          {tx.paymentMode}
                        </span>
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`inline-flex items-center px-2.5 py-0.5 rounded-md border text-[11px] font-bold tracking-wide ${badge.className}`}
                        >
                          {badge.label}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-[#383B36] dark:text-[#BDB9AF]">{tx.refundStatus}</td>
                      <td className="px-4 py-3 text-right">
                        {canReconcile ? (
                          <button
                            type="button"
                            disabled={reconcileMutation.isPending}
                            onClick={() => reconcileMutation.mutate(tx.paymentOrderId)}
                            className="px-2.5 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] text-[11px] font-semibold hover:bg-[#FAF8F3] dark:hover:bg-[#181A16] disabled:opacity-50 cursor-pointer"
                          >
                            Check Status
                          </button>
                        ) : (
                          <span className="text-[#9B9E94]">—</span>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-end gap-2 text-xs">
          <button
            type="button"
            disabled={page === 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
            className="px-3 py-1.5 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
          >
            Previous
          </button>
          <span>
            Page {page + 1} of {data.totalPages}
          </span>
          <button
            type="button"
            disabled={page + 1 >= data.totalPages}
            onClick={() => setPage((p) => p + 1)}
            className="px-3 py-1.5 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
          >
            Next
          </button>
        </div>
      )}
    </BillingLayout>
  )
}
