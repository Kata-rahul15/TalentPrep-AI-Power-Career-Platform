import { useState } from 'react'
import { AlertTriangle, X } from 'lucide-react'
import { cn } from '@/shared/utils/utils'

interface ConfirmActionModalProps {
  open: boolean
  title: string
  description: string
  confirmLabel: string
  destructive?: boolean
  requireReason?: boolean
  defaultReason?: string
  isPending?: boolean
  onCancel: () => void
  onConfirm: (reason: string) => void
}

export default function ConfirmActionModal({
  open,
  title,
  description,
  confirmLabel,
  destructive = false,
  requireReason = false,
  defaultReason = '',
  isPending = false,
  onCancel,
  onConfirm,
}: ConfirmActionModalProps) {
  const [draftReason, setDraftReason] = useState<string | null>(null)
  const reason = draftReason ?? defaultReason

  if (!open) return null

  const canSubmit = !isPending && (!requireReason || reason.trim().length >= 3)

  const handleCancel = () => {
    setDraftReason(null)
    onCancel()
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
      onClick={handleCancel}
    >
      <div
        className="w-full max-w-md rounded-2xl border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-6 shadow-xl space-y-4"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-modal-title"
      >
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div
              className={cn(
                'w-9 h-9 rounded-lg flex items-center justify-center shrink-0',
                destructive
                  ? 'bg-rose-500/12 text-rose-600 dark:text-rose-400'
                  : 'bg-[#CDF22B]/20 text-[#080908] dark:text-[#CDF22B]'
              )}
            >
              <AlertTriangle className="w-4.5 h-4.5" />
            </div>
            <h3
              id="confirm-modal-title"
              className="font-heading font-bold text-base text-[#080908] dark:text-[#FAF8F3]"
            >
              {title}
            </h3>
          </div>
          <button
            type="button"
            onClick={handleCancel}
            className="p-1 rounded-lg text-[#484B46] hover:bg-[#FAF8F3] dark:hover:bg-[#1A1C18] cursor-pointer"
            aria-label="Close modal"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <p className="text-xs text-[#2C2E2B] dark:text-[#E2DFD7] leading-relaxed">{description}</p>

        {requireReason && (
          <div className="space-y-1.5">
            <label className="block text-[11px] font-semibold text-[#383B36] dark:text-[#BDB9AF]">
              Audit Reason (required)
            </label>
            <textarea
              rows={3}
              value={reason}
              onChange={(e) => setDraftReason(e.target.value)}
              placeholder="Enter administrative justification for audit log..."
              className="w-full rounded-xl border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16] px-3 py-2 text-xs text-[#080908] dark:text-[#FAF8F3] focus:outline-none focus:ring-2 focus:ring-[#CDF22B]"
            />
          </div>
        )}

        <div className="flex items-center justify-end gap-2.5 pt-2">
          <button
            type="button"
            onClick={handleCancel}
            disabled={isPending}
            className="px-4 py-2 rounded-xl border border-[#E5E0D5] dark:border-[#232621] text-xs font-semibold text-[#383B36] dark:text-[#D8D5CB] hover:bg-[#FAF8F3] dark:hover:bg-[#181A16] cursor-pointer"
          >
            Cancel
          </button>
          <button
            type="button"
            disabled={!canSubmit}
            onClick={() => {
              const submitted = reason.trim()
              setDraftReason(null)
              onConfirm(submitted)
            }}
            className={cn(
              'px-4 py-2 rounded-xl text-xs font-bold transition-colors cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed',
              destructive
                ? 'bg-rose-600 hover:bg-rose-700 text-white'
                : 'bg-[#CDF22B] hover:bg-[#BCE01E] text-[#080908]'
            )}
          >
            {isPending ? 'Processing...' : confirmLabel}
          </button>
        </div>
      </div>
    </div>
  )
}
