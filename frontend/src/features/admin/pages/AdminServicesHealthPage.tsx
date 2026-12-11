import { useQuery } from '@tanstack/react-query'
import { RefreshCw, Server, Database } from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import { AdminErrorState, AdminSkeleton, AdminStatCard, StatusBadge } from '../components/AdminUi'
import { getErrorMessage } from '@/core/api/apiClient'

export default function AdminServicesHealthPage() {
  const healthQuery = useQuery({
    queryKey: ['admin', 'services-health'],
    queryFn: adminApi.getServicesHealth,
    refetchInterval: 30_000,
  })

  const data = healthQuery.data

  return (
    <AdminLayout
      title="Platform Health & Services"
      subtitle="Live Gateway-coordinated health probes across TalentPrep microservices and Redis revocation store."
      actions={
        <button
          type="button"
          onClick={() => healthQuery.refetch()}
          className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#CDF22B] text-[#080908] text-xs font-bold cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${healthQuery.isFetching ? 'animate-spin' : ''}`} />
          Run Health Check
        </button>
      }
    >
      {healthQuery.isLoading ? (
        <AdminSkeleton rows={5} />
      ) : healthQuery.error ? (
        <AdminErrorState message={getErrorMessage(healthQuery.error)} onRetry={() => healthQuery.refetch()} />
      ) : (
        data && (
          <div className="space-y-6">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
              <AdminStatCard
                label="Healthy Services"
                value={`${data.healthyCount} / ${data.totalCount}`}
                subvalue={`Last checked: ${new Date(data.checkedAt).toLocaleTimeString()}`}
                icon={Server}
                accent
              />
              <AdminStatCard
                label="Redis Revocation Store"
                value={data.redisUp ? 'CONNECTED' : 'UNAVAILABLE'}
                subvalue="Gateway fail-closed token & block store"
                icon={Database}
              />
              <AdminStatCard
                label="Overall Availability"
                value={`${Math.round((data.healthyCount / Math.max(1, data.totalCount)) * 100)}%`}
                subvalue="Live probe snapshot (30s auto-refresh)"
              />
            </div>

            <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden">
              <table className="w-full text-left text-xs">
                <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621]">
                  <tr>
                    <th className="py-3 px-4">Service</th>
                    <th className="py-3 px-3">Status</th>
                    <th className="py-3 px-3">Latency</th>
                    <th className="py-3 px-3">Last Check</th>
                    <th className="py-3 px-4">Details</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                  {data.services.map((s) => (
                    <tr key={s.service}>
                      <td className="py-3 px-4 font-mono font-bold">{s.service}</td>
                      <td className="py-3 px-3">
                        <StatusBadge status={s.status} />
                      </td>
                      <td className="py-3 px-3 font-mono">{s.latencyMs} ms</td>
                      <td className="py-3 px-3 font-mono text-[11px]">
                        {new Date(s.lastCheckedAt).toLocaleString()}
                      </td>
                      <td className="py-3 px-4 text-[#484B46] dark:text-[#9B9E94]">
                        {s.error ? <span className="text-rose-600 dark:text-rose-400">{s.error}</span> : 'Healthy'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )
      )}
    </AdminLayout>
  )
}
