import { Fragment, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  Calendar,
  ChevronDown,
  ChevronRight,
  Cpu,
  DollarSign,
  FileText,
  Filter,
  Info,
  RotateCcw,
  Video,
} from 'lucide-react'
import BillingLayout from '../components/BillingLayout'
import { billingApi } from '../services/billingApi'
import type { AiUsageRecordDto, DailyUsagePoint, FeatureSpendingItem, QuotaStatusItem } from '../types/billing.types'
import { cn } from '@/shared/utils/utils'

const FEATURE_FILTER_OPTIONS = [
  { value: 'ALL', label: 'All Features' },
  { value: 'RESUME_ANALYSIS', label: 'Resume Analysis' },
  { value: 'CAREER_AGENT', label: 'Career Agent' },
  { value: 'INTERVIEW_AI', label: 'Interview AI' },
  { value: 'RESUME_EMBEDDINGS', label: 'Resume Embeddings' },
  { value: 'OTHER_AI_OPERATIONS', label: 'Other AI Operations' },
]

const CATEGORY_COLORS: Record<string, string> = {
  RESUME_ANALYSIS: '#080908',
  CAREER_AGENT: '#4B5563',
  INTERVIEW_AI: '#CDF22B',
  RESUME_EMBEDDINGS: '#10B981',
  OTHER_AI_OPERATIONS: '#9CA3AF',
}

function formatUsd(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return 'Unavailable'
  }
  if (value === 0) return '$0.00'
  if (value < 0.01) return `$${value.toFixed(5)}`
  return `$${value.toFixed(4)}`
}

function formatInr(usdValue: number | null | undefined, rate: number): string | null {
  if (usdValue === null || usdValue === undefined || Number.isNaN(usdValue)) {
    return null
  }
  const inr = usdValue * rate
  if (inr === 0) return '₹0.00'
  if (inr < 0.01) return `₹${inr.toFixed(4)}`
  return `₹${inr.toFixed(2)}`
}

function formatFeatureLabel(row: AiUsageRecordDto): string {
  const f = (row.featureName || '').toUpperCase()
  const s = (row.sourceService || '').toUpperCase()
  if (f === 'RESUME_ANALYSIS') return 'Resume Analysis'
  if (f === 'AI_CAREER_AGENT') return 'Career Agent'
  if (f === 'AI_INTERVIEW' || s === 'INTERVIEW_SERVICE') return 'Interview AI'
  if (f === 'RESUME_EMBEDDING') return 'Resume Embeddings'
  if (f === 'RESUME_RAG') return 'Resume Q&A'
  if (f === 'JOB_MATCHING') return 'Job Matching'
  return f.replace(/_/g, ' ').toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase()) || 'AI Operation'
}

function formatOperationLabel(op: string): string {
  return (op || 'LLM_CALL')
    .replace(/_/g, ' ')
    .toLowerCase()
    .replace(/\b\w/g, (c) => c.toUpperCase())
}

function QuotaProgressCard({
  title,
  icon: Icon,
  quota,
}: {
  title: string
  icon: React.ComponentType<{ className?: string }>
  quota?: QuotaStatusItem
}) {
  const consumed = quota?.consumed ?? 0
  const limit = quota?.limit ?? 0
  const remaining = quota?.remaining ?? 0
  const pct = limit > 0 ? Math.min(100, Math.round((consumed / limit) * 100)) : 0
  const isExhausted = limit > 0 && remaining <= 0
  const isHigh = !isExhausted && pct >= 80

  return (
    <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 flex flex-col justify-between space-y-3 shadow-2xs">
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="text-xs font-semibold text-[#383B36] dark:text-[#BDB9AF]">{title}</p>
          <p className="font-mono font-black text-2xl text-[#080908] dark:text-[#FAF8F3] mt-1 tabular-nums">
            {consumed} <span className="text-base font-semibold text-[#383B36] dark:text-[#BDB9AF]">/ {limit}</span>
          </p>
        </div>
        <div className="w-9 h-9 rounded-lg bg-[#080908] text-[#CDF22B] flex items-center justify-center flex-shrink-0">
          <Icon className="w-4 h-4" />
        </div>
      </div>

      <div className="space-y-1.5">
        <div className="h-2 w-full rounded-full bg-[#F2EFE9] dark:bg-[#1A1C18] overflow-hidden">
          <div
            className={cn(
              'h-full rounded-full transition-all duration-300',
              isExhausted ? 'bg-red-500' : isHigh ? 'bg-amber-500' : 'bg-[#CDF22B]'
            )}
            style={{ width: `${Math.max(consumed > 0 ? 4 : 0, pct)}%` }}
          />
        </div>
        <div className="flex items-center justify-between text-[11px] text-[#383B36] dark:text-[#BDB9AF]">
          <span className={cn('font-medium', isExhausted && 'text-red-600 dark:text-red-400 font-semibold')}>
            {remaining} remaining
          </span>
          {quota?.periodEnd && (
            <span className="font-mono">Resets {new Date(quota.periodEnd).toLocaleDateString()}</span>
          )}
        </div>
      </div>
    </div>
  )
}

function DailyUsageTrendChart({
  data,
  showInr,
  usdToInrRate,
}: {
  data: DailyUsagePoint[]
  showInr: boolean
  usdToInrRate: number
}) {
  const [metric, setMetric] = useState<'requests' | 'cost'>('requests')
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null)

  const maxVal = useMemo(() => {
    const vals = data.map((d) => (metric === 'requests' ? d.requests : Number(d.estimatedCostUsd || 0)))
    return Math.max(metric === 'requests' ? 1 : 0.0001, ...vals)
  }, [data, metric])

  const hovered = hoveredIdx !== null ? data[hoveredIdx] : null

  return (
    <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4 shadow-2xs">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">
            Daily AI Operations & Usage Trends
          </h2>
          <p className="text-[11px] text-[#383B36] dark:text-[#BDB9AF] mt-0.5">
            Current billing period activity per day (UTC)
          </p>
        </div>

        <div className="flex items-center gap-2">
          <div className="inline-flex rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16] p-0.5 text-[11px]">
            <button
              type="button"
              onClick={() => setMetric('requests')}
              className={cn(
                'px-2.5 py-1 rounded-md font-semibold transition-colors cursor-pointer',
                metric === 'requests'
                  ? 'bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908]'
                  : 'text-[#383B36] dark:text-[#BDB9AF]'
              )}
            >
              Operations
            </button>
            <button
              type="button"
              onClick={() => setMetric('cost')}
              className={cn(
                'px-2.5 py-1 rounded-md font-semibold transition-colors cursor-pointer',
                metric === 'cost'
                  ? 'bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908]'
                  : 'text-[#383B36] dark:text-[#BDB9AF]'
              )}
            >
              Est. Cost
            </button>
          </div>
        </div>
      </div>

      <div className="h-6 flex items-center justify-between text-[11px] font-mono">
        {hovered ? (
          <>
            <span className="text-[#383B36] dark:text-[#BDB9AF]">{hovered.date}</span>
            <span className="font-bold text-[#080908] dark:text-[#CDF22B]">
              {hovered.requests} ops · {formatUsd(hovered.estimatedCostUsd)}
              {showInr ? ` (${formatInr(hovered.estimatedCostUsd, usdToInrRate)})` : ''}
            </span>
          </>
        ) : (
          <span className="text-[#383B36]/80 dark:text-[#BDB9AF]/80 font-sans">
            Hover over a bar to inspect daily operations and estimated cost
          </span>
        )}
      </div>

      {data.length === 0 ? (
        <div className="h-40 flex items-center justify-center text-xs text-[#383B36] dark:text-[#BDB9AF] bg-[#FAF8F3] dark:bg-[#181A16] rounded-lg border border-[#E5E0D5]/60 dark:border-[#232621]">
          No AI usage recorded in the current billing period yet.
        </div>
      ) : (
        <div className="space-y-2">
          <div className="h-40 flex items-end gap-1 pt-2 px-1">
            {data.map((point, idx) => {
              const rawVal = metric === 'requests' ? point.requests : Number(point.estimatedCostUsd || 0)
              const pct = rawVal > 0 ? Math.max(6, Math.round((rawVal / maxVal) * 100)) : 3
              const isActive = hoveredIdx === idx
              return (
                <div
                  key={point.date}
                  className="flex-1 h-full flex items-end cursor-pointer group"
                  onMouseEnter={() => setHoveredIdx(idx)}
                  onMouseLeave={() => setHoveredIdx(null)}
                  title={`${point.date}: ${point.requests} operations (${formatUsd(point.estimatedCostUsd)})`}
                >
                  <div
                    className={cn(
                      'w-full rounded-t-sm transition-all',
                      rawVal > 0
                        ? metric === 'requests'
                          ? 'bg-[#080908] dark:bg-[#CDF22B]'
                          : 'bg-[#CDF22B] border border-[#080908]/20'
                        : 'bg-[#E5E0D5]/70 dark:bg-[#232621]',
                      isActive && 'opacity-85 ring-1 ring-[#080908] dark:ring-[#CDF22B]'
                    )}
                    style={{ height: `${pct}%` }}
                  />
                </div>
              )
            })}
          </div>
          <div className="flex justify-between text-[10px] font-mono text-[#383B36] dark:text-[#BDB9AF] pt-1 border-t border-[#E5E0D5] dark:border-[#232621]">
            <span>{data[0]?.date}</span>
            {data.length > 2 && <span>{data[Math.floor(data.length / 2)]?.date}</span>}
            <span>{data[data.length - 1]?.date}</span>
          </div>
        </div>
      )}
    </div>
  )
}

function SpendingBreakdownCard({
  items,
  totalCostUsd,
  showInr,
  usdToInrRate,
}: {
  items: FeatureSpendingItem[]
  totalCostUsd: number
  showInr: boolean
  usdToInrRate: number
}) {
  const denom = totalCostUsd > 0 ? totalCostUsd : 1

  return (
    <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4 shadow-2xs">
      <div className="flex items-start justify-between gap-2">
        <div>
          <h2 className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">
            AI Spending Breakdown
          </h2>
          <p className="text-[11px] text-[#383B36] dark:text-[#BDB9AF] mt-0.5">
            Estimated provider spend by feature category
          </p>
        </div>
        <span className="px-2 py-0.5 rounded-md bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] text-[10px] font-mono font-semibold text-[#383B36] dark:text-[#BDB9AF]">
          {showInr ? 'USD + INR' : 'USD'}
        </span>
      </div>

      <div className="space-y-3">
        {items.map((item) => {
          const cost = Number(item.estimatedCostUsd || 0)
          const pct = totalCostUsd > 0 ? Math.round((cost / denom) * 1000) / 10 : 0
          const inrText = showInr ? formatInr(cost, usdToInrRate) : null
          const color = CATEGORY_COLORS[item.categoryKey] || '#9CA3AF'

          return (
            <div key={item.categoryKey} className="space-y-1.5">
              <div className="flex items-center justify-between gap-2 text-xs">
                <div className="flex items-center gap-2 min-w-0">
                  <span
                    className="w-2.5 h-2.5 rounded-full flex-shrink-0 border border-[#080908]/15"
                    style={{ backgroundColor: color }}
                  />
                  <span className="font-semibold text-[#080908] dark:text-[#FAF8F3] truncate">{item.label}</span>
                  <span className="text-[11px] font-mono text-[#383B36] dark:text-[#BDB9AF]">
                    ({item.requests})
                  </span>
                </div>
                <div className="text-right font-mono text-[11px] flex-shrink-0">
                  <span className="font-bold text-[#080908] dark:text-[#FAF8F3]">
                    {item.requests > 0 && item.pricedRequests === 0 ? 'Unavailable' : formatUsd(cost)}
                  </span>
                  {inrText && !(item.requests > 0 && item.pricedRequests === 0) && (
                    <span className="text-[#383B36] dark:text-[#BDB9AF] ml-1.5">({inrText})</span>
                  )}
                </div>
              </div>
              <div className="h-2 w-full rounded-full bg-[#F2EFE9] dark:bg-[#1A1C18] overflow-hidden">
                <div
                  className="h-full rounded-full transition-all duration-300"
                  style={{
                    width: `${Math.min(100, Math.max(cost > 0 ? 4 : 0, pct))}%`,
                    backgroundColor: color,
                  }}
                />
              </div>
            </div>
          )
        })}
      </div>
    </div>
  )
}

export default function UsageDashboardPage() {
  const [page, setPage] = useState(0)
  const [featureFilter, setFeatureFilter] = useState('ALL')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [showInr, setShowInr] = useState(true)
  const [expandedRowId, setExpandedRowId] = useState<string | null>(null)

  const { data: summary, isLoading: loadingSummary } = useQuery({
    queryKey: ['billing', 'usage', 'summary'],
    queryFn: billingApi.getUsageSummary,
  })

  const { data: history, isLoading: loadingHistory } = useQuery({
    queryKey: ['billing', 'usage', 'history', page, featureFilter, fromDate, toDate],
    queryFn: () =>
      billingApi.getUsageHistory(page, 15, {
        feature: featureFilter,
        fromDate: fromDate || undefined,
        toDate: toDate || undefined,
      }),
  })

  const resumeQuota = summary?.quotas?.find((q) => q.featureKey === 'RESUME_UPLOAD')
  const interviewQuota = summary?.quotas?.find((q) => q.featureKey === 'INTERVIEW_SESSION')
  const usdToInrRate = summary?.usdToInrRate ?? 85
  const estimatedCostUsd = Number(summary?.estimatedCostUsd ?? 0)
  const hasOnlyUnpriced = Boolean(summary && summary.totalAiRequests > 0 && (summary.pricedRequests ?? 0) === 0)

  const spendingCategories: FeatureSpendingItem[] = useMemo(() => {
    if (summary?.spendingByCategory?.length) {
      return summary.spendingByCategory
    }
    return FEATURE_FILTER_OPTIONS.filter((o) => o.value !== 'ALL').map((o) => ({
      categoryKey: o.value,
      label: o.label,
      requests: 0,
      inputTokens: 0,
      outputTokens: 0,
      estimatedCostUsd: 0,
      pricedRequests: 0,
      unpricedRequests: 0,
    }))
  }, [summary?.spendingByCategory])

  const handleResetFilters = () => {
    setFeatureFilter('ALL')
    setFromDate('')
    setToDate('')
    setPage(0)
  }

  return (
    <BillingLayout
      title="Usage & Quotas"
      subtitle="Track monthly subscription quotas, AI operations, and estimated model provider costs."
    >
      {/* Billing Period & Currency Controls */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[#080908]/10 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] px-4 py-3 text-xs">
        <div className="flex flex-wrap items-center gap-3 text-[#383B36] dark:text-[#BDB9AF]">
          <span className="inline-flex items-center gap-1.5 font-semibold text-[#080908] dark:text-[#FAF8F3]">
            <Calendar className="w-3.5 h-3.5" />
            Billing Cycle:
          </span>
          {summary ? (
            <span className="font-mono">
              {new Date(summary.periodStart).toLocaleDateString()} – {new Date(summary.periodEnd).toLocaleDateString()}
            </span>
          ) : (
            <span>Current Monthly Window</span>
          )}
          {summary?.periodEnd && (
            <span className="px-2 py-0.5 rounded-md bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] font-mono text-[11px]">
              Quota resets {new Date(summary.periodEnd).toLocaleDateString()}
            </span>
          )}
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setShowInr((v) => !v)}
            className={cn(
              'inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border text-[11px] font-semibold transition-colors cursor-pointer',
              showInr
                ? 'bg-[#080908] text-[#CDF22B] border-[#080908] dark:bg-[#CDF22B] dark:text-[#080908]'
                : 'bg-[#FAF8F3] text-[#383B36] border-[#E5E0D5] dark:bg-[#181A16] dark:text-[#BDB9AF] dark:border-[#232621]'
            )}
          >
            <span>{showInr ? `Showing USD + INR (1 USD = ₹${usdToInrRate})` : 'Show INR Equivalent'}</span>
          </button>
        </div>
      </div>

      {/* Overview KPI Grid */}
      {loadingSummary ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
          {[0, 1, 2, 3].map((idx) => (
            <div
              key={idx}
              className="h-32 rounded-xl border border-[#080908]/10 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] animate-pulse"
            />
          ))}
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
          <QuotaProgressCard title="Resume Analyses Used" icon={FileText} quota={resumeQuota} />
          <QuotaProgressCard title="Interview Sessions Used" icon={Video} quota={interviewQuota} />

          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 flex flex-col justify-between space-y-3 shadow-2xs">
            <div className="flex items-start justify-between gap-2">
              <div>
                <p className="text-xs font-semibold text-[#383B36] dark:text-[#BDB9AF]">
                  Estimated AI Cost This Period
                </p>
                <p className="font-mono font-black text-2xl text-[#080908] dark:text-[#FAF8F3] mt-1 tabular-nums">
                  {hasOnlyUnpriced ? 'Unavailable' : formatUsd(estimatedCostUsd)}
                </p>
              </div>
              <div className="w-9 h-9 rounded-lg bg-[#CDF22B] text-[#080908] flex items-center justify-center flex-shrink-0">
                <DollarSign className="w-4 h-4" />
              </div>
            </div>
            <div className="space-y-1 text-[11px] text-[#383B36] dark:text-[#BDB9AF]">
              {showInr && !hasOnlyUnpriced && (
                <p className="font-mono font-semibold text-[#080908] dark:text-[#CDF22B]">
                  ≈ {formatInr(estimatedCostUsd, usdToInrRate)} INR
                </p>
              )}
              <p className="inline-flex items-center gap-1">
                <Info className="w-3 h-3 flex-shrink-0" />
                <span>
                  Estimated API usage cost — separate from subscription charges.
                  {(summary?.unpricedRequests ?? 0) > 0 ? ` (${summary?.unpricedRequests} unpriced)` : ''}
                </span>
              </p>
            </div>
          </div>

          <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 flex flex-col justify-between space-y-3 shadow-2xs">
            <div className="flex items-start justify-between gap-2">
              <div>
                <p className="text-xs font-semibold text-[#383B36] dark:text-[#BDB9AF]">
                  Total AI Operations This Period
                </p>
                <p className="font-mono font-black text-2xl text-[#080908] dark:text-[#FAF8F3] mt-1 tabular-nums">
                  {(summary?.totalAiRequests ?? 0).toLocaleString()}
                </p>
              </div>
              <div className="w-9 h-9 rounded-lg bg-[#080908] text-[#CDF22B] flex items-center justify-center flex-shrink-0">
                <Activity className="w-4 h-4" />
              </div>
            </div>
            <p className="text-[11px] font-mono text-[#383B36] dark:text-[#BDB9AF]">
              {(summary?.totalInputTokens ?? 0).toLocaleString()} in · {(summary?.totalOutputTokens ?? 0).toLocaleString()} out tokens
            </p>
          </div>
        </div>
      )}

      {/* Analytics Row: Daily Operations Trend + AI Spending Breakdown */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <div className="lg:col-span-7">
          <DailyUsageTrendChart
            data={summary?.dailyTrend ?? []}
            showInr={showInr}
            usdToInrRate={usdToInrRate}
          />
        </div>
        <div className="lg:col-span-5">
          <SpendingBreakdownCard
            items={spendingCategories}
            totalCostUsd={estimatedCostUsd}
            showInr={showInr}
            usdToInrRate={usdToInrRate}
          />
        </div>
      </div>

      {/* AI Usage History Table with Filtering & Expandable Details */}
      <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-[#E5E0D5] dark:border-[#232621] flex flex-col lg:flex-row lg:items-center justify-between gap-3">
          <div>
            <h2 className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">
              AI Usage History
            </h2>
            <p className="text-[11px] text-[#383B36] dark:text-[#BDB9AF] mt-0.5">
              Click any row to inspect token counts, per-direction costs, and pricing metadata.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2 text-xs">
            <div className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16]">
              <Filter className="w-3.5 h-3.5 text-[#383B36] dark:text-[#BDB9AF]" />
              <select
                aria-label="Filter by AI feature"
                value={featureFilter}
                onChange={(e) => {
                  setFeatureFilter(e.target.value)
                  setPage(0)
                }}
                className="bg-transparent text-xs font-medium text-[#080908] dark:text-[#FAF8F3] focus:outline-none cursor-pointer"
              >
                {FEATURE_FILTER_OPTIONS.map((opt) => (
                  <option key={opt.value} value={opt.value} className="bg-[#FFFFFF] dark:bg-[#121311]">
                    {opt.label}
                  </option>
                ))}
              </select>
            </div>

            <input
              type="date"
              aria-label="From date"
              value={fromDate}
              onChange={(e) => {
                setFromDate(e.target.value)
                setPage(0)
              }}
              className="px-2.5 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16] text-xs font-mono text-[#080908] dark:text-[#FAF8F3]"
            />
            <span className="text-[#383B36] dark:text-[#BDB9AF]">to</span>
            <input
              type="date"
              aria-label="To date"
              value={toDate}
              onChange={(e) => {
                setToDate(e.target.value)
                setPage(0)
              }}
              className="px-2.5 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FAF8F3] dark:bg-[#181A16] text-xs font-mono text-[#080908] dark:text-[#FAF8F3]"
            />

            {(featureFilter !== 'ALL' || fromDate || toDate) && (
              <button
                type="button"
                onClick={handleResetFilters}
                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] text-[11px] font-semibold text-[#383B36] dark:text-[#BDB9AF] hover:text-[#080908] cursor-pointer"
              >
                <RotateCcw className="w-3 h-3" />
                Reset
              </button>
            )}
          </div>
        </div>

        {loadingHistory ? (
          <div className="p-6 text-sm text-[#383B36] dark:text-[#BDB9AF]">Loading AI usage history...</div>
        ) : !history?.content?.length ? (
          <div className="p-10 text-center space-y-1.5">
            <Cpu className="w-6 h-6 mx-auto text-[#383B36]/50 dark:text-[#BDB9AF]/50" />
            <p className="text-sm font-semibold text-[#080908] dark:text-[#FAF8F3]">
              No AI usage records match your filters
            </p>
            <p className="text-xs text-[#383B36] dark:text-[#BDB9AF]">
              AI operations from Resume Analysis, Career Agent, and Interview AI appear here after execution.
            </p>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621] text-[#383B36] dark:text-[#BDB9AF]">
                <tr>
                  <th className="w-8 px-3 py-3" />
                  <th className="px-4 py-3 font-bold">Date and Time</th>
                  <th className="px-4 py-3 font-bold">Feature / Operation</th>
                  <th className="px-4 py-3 font-bold">AI Provider</th>
                  <th className="px-4 py-3 font-bold">Model</th>
                  <th className="px-4 py-3 font-bold text-right">Estimated Cost</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {history.content.map((row) => {
                  const isExpanded = expandedRowId === row.id
                  const hasCost = row.costAmount !== null && row.costAmount !== undefined
                  const inrCost = showInr && hasCost ? formatInr(row.costAmount, usdToInrRate) : null

                  return (
                    <Fragment key={row.id}>
                      <tr
                        onClick={() => setExpandedRowId(isExpanded ? null : row.id)}
                        className="hover:bg-[#FAF8F3]/80 dark:hover:bg-[#181A16]/70 cursor-pointer transition-colors"
                        aria-expanded={isExpanded}
                      >
                        <td className="px-3 py-3 text-[#383B36] dark:text-[#BDB9AF]">
                          {isExpanded ? (
                            <ChevronDown className="w-3.5 h-3.5" />
                          ) : (
                            <ChevronRight className="w-3.5 h-3.5" />
                          )}
                        </td>
                        <td className="px-4 py-3 font-mono text-[11px] whitespace-nowrap text-[#080908] dark:text-[#FAF8F3]">
                          {new Date(row.usageTimestamp).toLocaleString()}
                        </td>
                        <td className="px-4 py-3">
                          <div className="font-semibold text-[#080908] dark:text-[#FAF8F3]">
                            {formatFeatureLabel(row)}
                          </div>
                          <div className="text-[11px] text-[#383B36] dark:text-[#BDB9AF]">
                            {formatOperationLabel(row.operationName)}
                          </div>
                        </td>
                        <td className="px-4 py-3">
                          <span className="inline-flex items-center px-2 py-0.5 rounded-md bg-[#FAF8F3] dark:bg-[#181A16] border border-[#E5E0D5] dark:border-[#232621] font-mono text-[11px] font-bold text-[#080908] dark:text-[#FAF8F3]">
                            {row.provider}
                          </span>
                        </td>
                        <td className="px-4 py-3 font-mono text-[11px] text-[#383B36] dark:text-[#D8D5CB]">
                          {row.model}
                        </td>
                        <td className="px-4 py-3 text-right font-mono whitespace-nowrap">
                          {hasCost ? (
                            <div>
                              <span className="font-bold text-[#080908] dark:text-[#CDF22B]">
                                {formatUsd(row.costAmount)}
                              </span>
                              {inrCost && (
                                <span className="block text-[10px] text-[#383B36] dark:text-[#BDB9AF]">
                                  {inrCost}
                                </span>
                              )}
                            </div>
                          ) : (
                            <span className="inline-flex items-center px-2 py-0.5 rounded-md bg-amber-500/10 text-amber-700 dark:text-amber-300 border border-amber-500/20 text-[10px] font-semibold">
                              Unavailable
                            </span>
                          )}
                        </td>
                      </tr>

                      {isExpanded && (
                        <tr className="bg-[#FAF8F3] dark:bg-[#181A16]">
                          <td colSpan={6} className="px-5 py-4">
                            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4 text-xs">
                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Input Tokens
                                </p>
                                <p className="font-mono font-bold text-[#080908] dark:text-[#FAF8F3] mt-0.5 tabular-nums">
                                  {row.inputTokens.toLocaleString()}
                                </p>
                                {row.cachedInputTokens > 0 && (
                                  <p className="text-[10px] font-mono text-[#383B36] dark:text-[#BDB9AF]">
                                    ({row.cachedInputTokens.toLocaleString()} cached)
                                  </p>
                                )}
                              </div>

                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Output Tokens
                                </p>
                                <p className="font-mono font-bold text-[#080908] dark:text-[#FAF8F3] mt-0.5 tabular-nums">
                                  {row.outputTokens.toLocaleString()}
                                </p>
                              </div>

                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Input Cost
                                </p>
                                <p className="font-mono font-bold text-[#080908] dark:text-[#FAF8F3] mt-0.5 tabular-nums">
                                  {formatUsd(row.inputCost)}
                                </p>
                              </div>

                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Output Cost
                                </p>
                                <p className="font-mono font-bold text-[#080908] dark:text-[#FAF8F3] mt-0.5 tabular-nums">
                                  {formatUsd(row.outputCost)}
                                </p>
                              </div>

                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Total Estimated Cost
                                </p>
                                <p className="font-mono font-bold text-[#080908] dark:text-[#CDF22B] mt-0.5 tabular-nums">
                                  {formatUsd(row.costAmount)}
                                  {inrCost ? ` (${inrCost})` : ''}
                                </p>
                              </div>

                              <div>
                                <p className="text-[10px] font-mono uppercase tracking-wider text-[#383B36] dark:text-[#BDB9AF]">
                                  Provider & Model
                                </p>
                                <p className="font-mono font-semibold text-[#080908] dark:text-[#FAF8F3] mt-0.5 truncate" title={`${row.provider} · ${row.model}`}>
                                  {row.provider} · {row.model}
                                </p>
                                <p className="text-[10px] font-mono text-[#383B36] dark:text-[#BDB9AF]">
                                  {row.costStatus}
                                  {row.pricingVersion ? ` · ${row.pricingVersion}` : ''}
                                </p>
                              </div>
                            </div>
                          </td>
                        </tr>
                      )}
                    </Fragment>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {history && history.totalPages > 1 && (
        <div className="flex items-center justify-between gap-2 text-xs">
          <span className="text-[#383B36] dark:text-[#BDB9AF] font-mono">
            {history.totalElements} records total
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={page === 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] disabled:opacity-40 cursor-pointer"
            >
              Previous
            </button>
            <span className="font-mono">
              Page {page + 1} of {history.totalPages}
            </span>
            <button
              type="button"
              disabled={page + 1 >= history.totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="px-3 py-1.5 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] disabled:opacity-40 cursor-pointer"
            >
              Next
            </button>
          </div>
        </div>
      )}
    </BillingLayout>
  )
}
