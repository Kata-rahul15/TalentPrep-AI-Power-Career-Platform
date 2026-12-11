import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Search } from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import { AdminEmptyState, AdminErrorState, AdminSkeleton, StatusBadge } from '../components/AdminUi'
import { getErrorMessage } from '@/core/api/apiClient'

type AuditSource = 'auth' | 'billing'

export default function AdminAuditLogsPage() {
  const [source, setSource] = useState<AuditSource>('auth')
  const [query, setQuery] = useState('')
  const [actionFilter, setActionFilter] = useState('')
  const [page, setPage] = useState(0)

  const authLogsQuery = useQuery({
    queryKey: ['admin', 'audit-logs', 'auth', query, actionFilter, page],
    queryFn: () =>
      adminApi.getAuthAuditLogs({
        query: query || undefined,
        action: actionFilter || undefined,
        page,
        size: 25,
      }),
    enabled: source === 'auth',
  })

  const billingLogsQuery = useQuery({
    queryKey: ['admin', 'audit-logs', 'billing', query, actionFilter, page],
    queryFn: () =>
      adminApi.getBillingAuditLogs({
        query: query || undefined,
        action: actionFilter || undefined,
        page,
        size: 25,
      }),
    enabled: source === 'billing',
  })

  const activeQuery = source === 'auth' ? authLogsQuery : billingLogsQuery
  const totalPages = activeQuery.data?.totalPages ?? 0

  return (
    <AdminLayout
      title="Admin Audit Logs"
      subtitle="Immutable administrative audit trail across account access controls, RBAC changes, subscriptions, and platform settings."
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex gap-2">
          <button
            type="button"
            onClick={() => {
              setSource('auth')
              setPage(0)
            }}
            className={`px-3.5 py-2 rounded-lg text-xs font-bold cursor-pointer ${
              source === 'auth'
                ? 'bg-[#CDF22B] text-[#080908]'
                : 'bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621]'
            }`}
          >
            Identity & RBAC Logs
          </button>
          <button
            type="button"
            onClick={() => {
              setSource('billing')
              setPage(0)
            }}
            className={`px-3.5 py-2 rounded-lg text-xs font-bold cursor-pointer ${
              source === 'billing'
                ? 'bg-[#CDF22B] text-[#080908]'
                : 'bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621]'
            }`}
          >
            Billing & Settings Logs
          </button>
        </div>

        <div className="flex flex-wrap gap-2 text-xs">
          <div className="relative">
            <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-[#484B46]" />
            <input
              type="search"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value)
                setPage(0)
              }}
              placeholder="Search admin, target, or reason..."
              className="pl-8 pr-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] w-64"
            />
          </div>
          <input
            type="text"
            value={actionFilter}
            onChange={(e) => {
              setActionFilter(e.target.value)
              setPage(0)
            }}
            placeholder="Exact action filter..."
            className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] w-44"
          />
        </div>
      </div>

      {activeQuery.isLoading ? (
        <AdminSkeleton rows={6} />
      ) : activeQuery.error ? (
        <AdminErrorState message={getErrorMessage(activeQuery.error)} onRetry={() => activeQuery.refetch()} />
      ) : !(activeQuery.data?.content ?? []).length ? (
        <AdminEmptyState
          title="No audit events found"
          description="Administrative actions will be permanently recorded here."
        />
      ) : (
        <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621]">
                <tr>
                  <th className="py-3 px-4">Timestamp</th>
                  <th className="py-3 px-3">Admin</th>
                  <th className="py-3 px-3">Action</th>
                  <th className="py-3 px-3">Target</th>
                  <th className="py-3 px-3">Reason</th>
                  {source === 'auth' && <th className="py-3 px-3">Result</th>}
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {source === 'auth'
                  ? (authLogsQuery.data?.content ?? []).map((l) => (
                      <tr key={l.id}>
                        <td className="py-2.5 px-4 font-mono text-[11px]">
                          {new Date(l.createdAt).toLocaleString()}
                        </td>
                        <td className="py-2.5 px-3">{l.adminEmail}</td>
                        <td className="py-2.5 px-3 font-mono font-bold">{l.action}</td>
                        <td className="py-2.5 px-3 font-mono text-[11px]">
                          {l.targetEmail || l.targetUserId || '—'}
                        </td>
                        <td className="py-2.5 px-3 max-w-xs truncate" title={l.reason}>
                          {l.reason}
                        </td>
                        <td className="py-2.5 px-3">
                          <StatusBadge status={l.result} />
                        </td>
                      </tr>
                    ))
                  : (billingLogsQuery.data?.content ?? []).map((l) => (
                      <tr key={l.id}>
                        <td className="py-2.5 px-4 font-mono text-[11px]">
                          {new Date(l.createdAt).toLocaleString()}
                        </td>
                        <td className="py-2.5 px-3">{l.adminEmail || l.adminUserId}</td>
                        <td className="py-2.5 px-3 font-mono font-bold">{l.action}</td>
                        <td className="py-2.5 px-3 font-mono text-[11px]">{l.targetUserId || '—'}</td>
                        <td className="py-2.5 px-3 max-w-xs truncate" title={l.reason}>
                          {l.reason}
                        </td>
                      </tr>
                    ))}
              </tbody>
            </table>
          </div>

          {totalPages > 1 && (
            <div className="flex items-center justify-between px-4 py-3 border-t border-[#E5E0D5] dark:border-[#232621] text-xs">
              <span>
                Page {page + 1} of {totalPages}
              </span>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                  className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                >
                  Previous
                </button>
                <button
                  type="button"
                  disabled={page + 1 >= totalPages}
                  onClick={() => setPage((p) => p + 1)}
                  className="px-3 py-1 rounded border border-[#E5E0D5] dark:border-[#232621] disabled:opacity-40 cursor-pointer"
                >
                  Next
                </button>
              </div>
            </div>
          )}
        </div>
      )}
    </AdminLayout>
  )
}
