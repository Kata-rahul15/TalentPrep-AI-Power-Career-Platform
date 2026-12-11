import { useState } from 'react'

interface SeriesPoint {
  label: string
  value: number
  secondaryLabel?: string
}

export function TrendBarChart({
  title,
  subtitle,
  data,
  valueFormatter = (v: number) => String(v),
  accentColor = '#CDF22B',
}: {
  title: string
  subtitle?: string
  data: SeriesPoint[]
  valueFormatter?: (value: number) => string
  accentColor?: string
}) {
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null)
  const maxVal = Math.max(1, ...data.map((d) => d.value))
  const hovered = hoveredIdx !== null ? data[hoveredIdx] : null

  return (
    <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4">
      <div className="flex items-start justify-between gap-2">
        <div>
          <h3 className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">{title}</h3>
          {subtitle && (
            <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94] mt-0.5">{subtitle}</p>
          )}
        </div>
        {hovered && (
          <div className="text-right font-mono text-[11px]">
            <div className="font-bold text-[#080908] dark:text-[#CDF22B]">{valueFormatter(hovered.value)}</div>
            <div className="text-[#484B46] dark:text-[#9B9E94]">{hovered.label}</div>
          </div>
        )}
      </div>

      {data.length === 0 ? (
        <div className="h-36 flex items-center justify-center text-xs text-[#484B46] dark:text-[#9B9E94]">
          No data points in selected window
        </div>
      ) : (
        <div className="space-y-2">
          <div className="h-36 flex items-end gap-1 pt-2">
            {data.map((d, idx) => {
              const pct = Math.max(4, Math.round((d.value / maxVal) * 100))
              return (
                <div
                  key={d.label + idx}
                  className="flex-1 h-full flex items-end group cursor-pointer"
                  onMouseEnter={() => setHoveredIdx(idx)}
                  onMouseLeave={() => setHoveredIdx(null)}
                  title={`${d.label}: ${valueFormatter(d.value)}`}
                >
                  <div
                    className="w-full rounded-t-sm transition-opacity group-hover:opacity-80"
                    style={{
                      height: `${pct}%`,
                      backgroundColor: d.value > 0 ? accentColor : 'rgba(148, 163, 184, 0.2)',
                    }}
                  />
                </div>
              )
            })}
          </div>
          <div className="flex justify-between text-[10px] font-mono text-[#484B46] dark:text-[#9B9E94]">
            <span>{data[0]?.label}</span>
            <span>{data[Math.floor(data.length / 2)]?.label}</span>
            <span>{data[data.length - 1]?.label}</span>
          </div>
        </div>
      )}
    </div>
  )
}

export function DistributionListChart({
  title,
  subtitle,
  items,
  valueFormatter = (v: number) => String(v),
}: {
  title: string
  subtitle?: string
  items: Array<{ label: string; value: number; color?: string }>
  valueFormatter?: (value: number) => string
}) {
  const total = Math.max(
    1,
    items.reduce((acc, item) => acc + item.value, 0)
  )

  return (
    <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-5 space-y-4">
      <div>
        <h3 className="font-heading font-bold text-sm text-[#080908] dark:text-[#FAF8F3]">{title}</h3>
        {subtitle && (
          <p className="text-[11px] text-[#484B46] dark:text-[#9B9E94] mt-0.5">{subtitle}</p>
        )}
      </div>

      {items.length === 0 ? (
        <p className="text-xs text-[#484B46] dark:text-[#9B9E94]">No distribution data available.</p>
      ) : (
        <div className="space-y-3">
          {items.map((item) => {
            const pct = Math.round((item.value / total) * 1000) / 10
            return (
              <div key={item.label} className="space-y-1">
                <div className="flex items-center justify-between text-xs">
                  <span className="font-semibold text-[#080908] dark:text-[#FAF8F3]">{item.label}</span>
                  <span className="font-mono text-[11px] text-[#383B36] dark:text-[#BDB9AF]">
                    {valueFormatter(item.value)} ({pct}%)
                  </span>
                </div>
                <div className="h-2 w-full rounded-full bg-[#F2EFE9] dark:bg-[#1A1C18] overflow-hidden">
                  <div
                    className="h-full rounded-full transition-all duration-300"
                    style={{
                      width: `${Math.min(100, Math.max(item.value > 0 ? 3 : 0, pct))}%`,
                      backgroundColor: item.color || '#CDF22B',
                    }}
                  />
                </div>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
