import React from 'react'
import { AlertTriangle, Inbox, RefreshCw } from 'lucide-react'
import { cn } from '@/shared/utils/utils'

export function AdminStatCard({
  label,
  value,
  subvalue,
  icon: Icon,
  accent = false,
}: {
  label: string
  value: string | number
  subvalue?: string
  icon?: React.ComponentType<{ className?: string }>
  accent?: boolean
}) {
  return (
    <div
      className={cn(
        'rounded-xl border p-4 transition-colors',
        accent
          ? 'bg-[#080908] text-[#FAF8F3] border-[#080908] dark:bg-[#121311] dark:border-[#CDF22B]/40'
          : 'bg-[#FFFFFF] dark:bg-[#121311] border-[#080908]/12 dark:border-[#232621]'
      )}
    >
      <div className="flex items-start justify-between gap-2">
        <p
          className={cn(
            'text-[11px] font-semibold',
            accent ? 'text-[#BDB9AF]' : 'text-[#383B36] dark:text-[#BDB9AF]'
          )}
        >
          {label}
        </p>
        {Icon && (
          <div
            className={cn(
              'w-7 h-7 rounded-lg flex items-center justify-center shrink-0',
              accent
                ? 'bg-[#CDF22B] text-[#080908]'
                : 'bg-[#FAF8F3] dark:bg-[#181A16] text-[#080908] dark:text-[#CDF22B]'
            )}
          >
            <Icon className="w-3.5 h-3.5" />
          </div>
        )}
      </div>
      <p
        className={cn(
          'mt-2 font-mono font-black text-xl sm:text-2xl tabular-nums tracking-tight',
          accent ? 'text-[#CDF22B]' : 'text-[#080908] dark:text-[#FAF8F3]'
        )}
      >
        {value}
      </p>
      {subvalue && (
        <p className={cn('mt-1 text-[11px]', accent ? 'text-[#D8D5CB]' : 'text-[#484B46] dark:text-[#9B9E94]')}>
          {subvalue}
        </p>
      )}
    </div>
  )
}

export function StatusBadge({ status }: { status?: string | null }) {
  const s = (status || 'UNKNOWN').toUpperCase()
  const styles =
    s === 'ACTIVE' || s === 'SUCCEEDED' || s === 'UP' || s === 'READY' || s === 'SUCCESS' || s === 'CALCULATED'
      ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-400 border-emerald-500/25'
      : s === 'SUSPENDED' || s === 'PENDING' || s === 'PROCESSING' || s === 'EXPIRED' || s === 'WAKING'
        ? 'bg-amber-500/12 text-amber-700 dark:text-amber-400 border-amber-500/25'
        : s === 'BLOCKED' || s === 'FAILED' || s === 'REVOKED' || s === 'DELETED' || s === 'DOWN' || s === 'REJECTED'
          ? 'bg-rose-500/12 text-rose-700 dark:text-rose-400 border-rose-500/25'
          : 'bg-slate-500/12 text-slate-700 dark:text-slate-300 border-slate-500/25'

  return (
    <span className={cn('inline-flex items-center px-2 py-0.5 rounded-md border text-[10px] font-bold tracking-wide', styles)}>
      {s}
    </span>
  )
}

export function PlanBadge({ planCode }: { planCode?: string | null }) {
  const p = (planCode || 'FREE').toUpperCase()
  const styles =
    p === 'PRO_PLUS'
      ? 'bg-[#080908] text-[#CDF22B] border-[#080908] dark:bg-[#CDF22B] dark:text-[#080908]'
      : p === 'PRO'
        ? 'bg-[#CDF22B]/25 text-[#080908] dark:text-[#CDF22B] border-[#CDF22B]/50'
        : 'bg-[#F2EFE9] dark:bg-[#1A1C18] text-[#383B36] dark:text-[#D8D5CB] border-[#E5E0D5] dark:border-[#232621]'

  return (
    <span className={cn('inline-flex items-center px-2 py-0.5 rounded-md border text-[10px] font-mono font-bold', styles)}>
      {p}
    </span>
  )
}

export function RoleBadge({ role }: { role?: string | null }) {
  const isAdmin = (role || '').toUpperCase().includes('ADMIN')
  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded-md border text-[10px] font-mono font-bold',
        isAdmin
          ? 'bg-violet-500/12 text-violet-700 dark:text-violet-300 border-violet-500/25'
          : 'bg-slate-500/10 text-slate-700 dark:text-slate-300 border-slate-500/20'
      )}
    >
      {isAdmin ? 'ROLE_ADMIN' : 'ROLE_USER'}
    </span>
  )
}

export function AdminSkeleton({ rows = 4 }: { rows?: number }) {
  return (
    <div className="space-y-3 animate-pulse">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {Array.from({ length: 4 }).map((_, i) => (
          <div key={i} className="h-24 rounded-xl bg-[#E5E0D5]/50 dark:bg-[#1A1C18]" />
        ))}
      </div>
      <div className="rounded-xl border border-[#E5E0D5] dark:border-[#232621] p-4 space-y-2.5 bg-[#FFFFFF] dark:bg-[#121311]">
        {Array.from({ length: rows }).map((_, i) => (
          <div key={i} className="h-9 rounded-lg bg-[#E5E0D5]/40 dark:bg-[#1A1C18]" />
        ))}
      </div>
    </div>
  )
}

export function AdminEmptyState({ title, description }: { title: string; description: string }) {
  return (
    <div className="rounded-xl border border-dashed border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-10 text-center space-y-2">
      <div className="w-10 h-10 rounded-xl bg-[#FAF8F3] dark:bg-[#181A16] mx-auto flex items-center justify-center text-[#383B36] dark:text-[#BDB9AF]">
        <Inbox className="w-5 h-5" />
      </div>
      <p className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">{title}</p>
      <p className="text-xs text-[#484B46] dark:text-[#9B9E94] max-w-md mx-auto">{description}</p>
    </div>
  )
}

export function AdminErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="rounded-xl border border-rose-500/30 bg-rose-500/5 p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
      <div className="flex items-start gap-3">
        <AlertTriangle className="w-5 h-5 text-rose-600 dark:text-rose-400 shrink-0 mt-0.5" />
        <div>
          <p className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">
            Unable to load administrative data
          </p>
          <p className="text-xs text-rose-700 dark:text-rose-300 mt-0.5">{message}</p>
        </div>
      </div>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908] text-xs font-bold cursor-pointer shrink-0"
        >
          <RefreshCw className="w-3.5 h-3.5" />
          Retry
        </button>
      )}
    </div>
  )
}
