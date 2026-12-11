import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { Eye, Search, ShieldOff, ShieldCheck, Ban, RefreshCw, Trash2, KeyRound } from 'lucide-react'
import AdminLayout from '../components/AdminLayout'
import { adminApi } from '../services/adminApi'
import {
  AdminEmptyState,
  AdminErrorState,
  AdminSkeleton,
  PlanBadge,
  RoleBadge,
  StatusBadge,
} from '../components/AdminUi'
import ConfirmActionModal from '../components/ConfirmActionModal'
import { useAuth } from '@/core/auth/authService'
import { getErrorMessage } from '@/core/api/apiClient'
import type { AdminUserDto, UserStatusAction } from '../types/admin.types'

type PendingAction =
  | { kind: 'status'; user: AdminUserDto; action: UserStatusAction; title: string; desc: string; destructive: boolean }
  | { kind: 'role'; user: AdminUserDto; role: 'ROLE_USER' | 'ROLE_ADMIN'; title: string; desc: string; destructive: boolean }
  | { kind: 'delete'; user: AdminUserDto; title: string; desc: string; destructive: boolean }

export default function AdminUsersPage() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { user: currentAdmin, showToast } = useAuth()

  const [query, setQuery] = useState('')
  const [roleFilter, setRoleFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [planFilter, setPlanFilter] = useState('')
  const [sortBy, setSortBy] = useState('createdAt')
  const [sortDir, setSortDir] = useState('desc')
  const [page, setPage] = useState(0)
  const [pendingAction, setPendingAction] = useState<PendingAction | null>(null)

  const usersQuery = useQuery({
    queryKey: ['admin', 'users', query, roleFilter, statusFilter, planFilter, sortBy, sortDir, page],
    queryFn: () =>
      adminApi.listUsers({
        query,
        role: roleFilter,
        status: statusFilter,
        planCode: planFilter,
        sortBy,
        sortDir,
        page,
        size: 15,
      }),
  })

  const statusMutation = useMutation({
    mutationFn: ({ userId, action, reason }: { userId: string; action: UserStatusAction; reason: string }) =>
      adminApi.updateUserStatus(userId, action, reason),
    onSuccess: () => {
      setPendingAction(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('Account status updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const roleMutation = useMutation({
    mutationFn: ({ userId, role, reason }: { userId: string; role: 'ROLE_USER' | 'ROLE_ADMIN'; reason: string }) =>
      adminApi.updateUserRole(userId, role, reason),
    onSuccess: () => {
      setPendingAction(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('User role updated.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const deleteMutation = useMutation({
    mutationFn: ({ userId, reason }: { userId: string; reason: string }) =>
      adminApi.deleteUser(userId, reason),
    onSuccess: () => {
      setPendingAction(null)
      queryClient.invalidateQueries({ queryKey: ['admin'] })
      showToast('User account soft-deleted and access revoked.', 'success')
    },
    onError: (err) => showToast(getErrorMessage(err), 'error'),
  })

  const handleConfirm = (reason: string) => {
    if (!pendingAction) return
    if (pendingAction.kind === 'status') {
      statusMutation.mutate({ userId: pendingAction.user.userId, action: pendingAction.action, reason })
    } else if (pendingAction.kind === 'role') {
      roleMutation.mutate({ userId: pendingAction.user.userId, role: pendingAction.role, reason })
    } else {
      deleteMutation.mutate({ userId: pendingAction.user.userId, reason })
    }
  }

  const users = usersQuery.data?.content ?? []
  const totalPages = usersQuery.data?.totalPages ?? 0

  return (
    <AdminLayout
      title="User Management"
      subtitle="Search, inspect, manage roles, enforce access controls, and review subscription entitlements."
    >
      {/* Filters */}
      <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-6 gap-3 text-xs">
        <div className="lg:col-span-2 relative">
          <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-[#484B46] dark:text-[#9B9E94]" />
          <input
            type="search"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value)
              setPage(0)
            }}
            placeholder="Search email, name, or UUID..."
            className="w-full pl-8 pr-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-transparent"
          />
        </div>
        <select
          value={roleFilter}
          onChange={(e) => {
            setRoleFilter(e.target.value)
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Roles</option>
          <option value="ROLE_USER">ROLE_USER</option>
          <option value="ROLE_ADMIN">ROLE_ADMIN</option>
        </select>
        <select
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value)
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Statuses</option>
          <option value="ACTIVE">ACTIVE</option>
          <option value="BLOCKED">BLOCKED</option>
          <option value="SUSPENDED">SUSPENDED</option>
          <option value="DELETED">DELETED</option>
        </select>
        <select
          value={planFilter}
          onChange={(e) => {
            setPlanFilter(e.target.value)
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="">All Plans</option>
          <option value="FREE">FREE</option>
          <option value="PRO">PRO</option>
          <option value="PRO_PLUS">PRO_PLUS</option>
        </select>
        <select
          value={`${sortBy}:${sortDir}`}
          onChange={(e) => {
            const [sb, sd] = e.target.value.split(':')
            setSortBy(sb)
            setSortDir(sd)
            setPage(0)
          }}
          className="px-3 py-2 rounded-lg border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311]"
        >
          <option value="createdAt:desc">Newest First</option>
          <option value="createdAt:asc">Oldest First</option>
          <option value="lastLoginAt:desc">Recent Login</option>
          <option value="email:asc">Email A–Z</option>
        </select>
      </div>

      {usersQuery.isLoading ? (
        <AdminSkeleton rows={6} />
      ) : usersQuery.error ? (
        <AdminErrorState message={getErrorMessage(usersQuery.error)} onRetry={() => usersQuery.refetch()} />
      ) : users.length === 0 ? (
        <AdminEmptyState
          title="No matching users"
          description="Adjust your search query or filters to view registered platform accounts."
        />
      ) : (
        <div className="rounded-xl border border-[#080908]/12 dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#FAF8F3] dark:bg-[#181A16] border-b border-[#E5E0D5] dark:border-[#232621] text-[#383B36] dark:text-[#BDB9AF]">
                <tr>
                  <th className="py-3 px-4">User</th>
                  <th className="py-3 px-3">Role</th>
                  <th className="py-3 px-3">Account Status</th>
                  <th className="py-3 px-3">Subscription</th>
                  <th className="py-3 px-3">Last Login</th>
                  <th className="py-3 px-3">Registered</th>
                  <th className="py-3 px-4 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E5E0D5] dark:divide-[#232621]">
                {users.map((u) => {
                  const isSelf = currentAdmin?.email === u.email
                  const isAdmin = u.role?.toUpperCase().includes('ADMIN')
                  return (
                    <tr key={u.userId} className="hover:bg-[#FAF8F3]/60 dark:hover:bg-[#181A16]/60">
                      <td className="py-3 px-4">
                        <div className="font-semibold text-[#080908] dark:text-[#FAF8F3]">
                          {u.username}{' '}
                          {isSelf && (
                            <span className="ml-1 text-[10px] font-mono text-[#15803D] dark:text-[#CDF22B]">
                              (You)
                            </span>
                          )}
                        </div>
                        <div className="text-[11px] text-[#484B46] dark:text-[#9B9E94]">{u.email}</div>
                      </td>
                      <td className="py-3 px-3">
                        <RoleBadge role={u.role} />
                      </td>
                      <td className="py-3 px-3">
                        <StatusBadge status={u.status} />
                      </td>
                      <td className="py-3 px-3">
                        <div className="flex items-center gap-1.5">
                          <PlanBadge planCode={u.planCode} />
                          {u.entitlementExpiresAt && (
                            <span className="text-[10px] font-mono text-[#484B46] dark:text-[#9B9E94]">
                              {new Date(u.entitlementExpiresAt).toLocaleDateString()}
                            </span>
                          )}
                        </div>
                      </td>
                      <td className="py-3 px-3 font-mono text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                        {u.lastLoginAt ? new Date(u.lastLoginAt).toLocaleDateString() : '—'}
                      </td>
                      <td className="py-3 px-3 font-mono text-[11px] text-[#484B46] dark:text-[#9B9E94]">
                        {u.createdAt ? new Date(u.createdAt).toLocaleDateString() : '—'}
                      </td>
                      <td className="py-3 px-4">
                        <div className="flex items-center justify-end gap-1.5 flex-wrap">
                          <button
                            type="button"
                            onClick={() => navigate(`/admin/users/${u.userId}`)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-md border border-[#E5E0D5] dark:border-[#232621] hover:border-[#080908] dark:hover:border-[#CDF22B] font-semibold cursor-pointer"
                            title="View Details"
                          >
                            <Eye className="w-3 h-3" />
                            View
                          </button>

                          {!isSelf && u.status === 'ACTIVE' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'status',
                                  user: u,
                                  action: 'BLOCK',
                                  title: `Block ${u.email}?`,
                                  desc: 'Blocking immediately revokes active tokens and prevents login across all TalentPrep services.',
                                  destructive: true,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-rose-500/12 text-rose-700 dark:text-rose-400 font-semibold cursor-pointer"
                              title="Block User"
                            >
                              <Ban className="w-3 h-3" />
                              Block
                            </button>
                          )}

                          {u.status === 'BLOCKED' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'status',
                                  user: u,
                                  action: 'UNBLOCK',
                                  title: `Unblock ${u.email}?`,
                                  desc: 'Restores ACTIVE status and removes the Redis restriction block.',
                                  destructive: false,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-emerald-500/12 text-emerald-700 dark:text-emerald-400 font-semibold cursor-pointer"
                            >
                              <RefreshCw className="w-3 h-3" />
                              Unblock
                            </button>
                          )}

                          {u.status === 'SUSPENDED' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'status',
                                  user: u,
                                  action: 'REACTIVATE',
                                  title: `Reactivate ${u.email}?`,
                                  desc: 'Reactivates suspended account to ACTIVE.',
                                  destructive: false,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-emerald-500/12 text-emerald-700 dark:text-emerald-400 font-semibold cursor-pointer"
                            >
                              Reactivate
                            </button>
                          )}

                          {u.status === 'DELETED' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'status',
                                  user: u,
                                  action: 'RESTORE',
                                  title: `Restore ${u.email}?`,
                                  desc: 'Restores soft-deleted user account to ACTIVE.',
                                  destructive: false,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-emerald-500/12 text-emerald-700 dark:text-emerald-400 font-semibold cursor-pointer"
                            >
                              Restore
                            </button>
                          )}

                          {!isSelf && u.status === 'ACTIVE' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'role',
                                  user: u,
                                  role: isAdmin ? 'ROLE_USER' : 'ROLE_ADMIN',
                                  title: isAdmin ? `Revoke ADMIN role from ${u.email}?` : `Grant ROLE_ADMIN to ${u.email}?`,
                                  desc: isAdmin
                                    ? 'Demotes user to ROLE_USER and revokes active sessions. Protected if this is the last active admin.'
                                    : 'Grants full platform administrator privileges (ROLE_ADMIN).',
                                  destructive: isAdmin,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md border border-[#E5E0D5] dark:border-[#232621] font-semibold cursor-pointer"
                              title={isAdmin ? 'Revoke Admin' : 'Grant Admin'}
                            >
                              {isAdmin ? <ShieldOff className="w-3 h-3" /> : <ShieldCheck className="w-3 h-3" />}
                              {isAdmin ? 'Demote' : 'Make Admin'}
                            </button>
                          )}

                          <button
                            type="button"
                            onClick={() =>
                              setPendingAction({
                                kind: 'status',
                                user: u,
                                action: 'REVOKE_SESSIONS',
                                title: `Revoke sessions for ${u.email}?`,
                                desc: 'Invalidates all active access and refresh tokens without changing account status.',
                                destructive: false,
                              })
                            }
                            className="inline-flex items-center gap-1 px-2 py-1 rounded-md border border-[#E5E0D5] dark:border-[#232621] font-semibold cursor-pointer"
                            title="Revoke Sessions"
                          >
                            <KeyRound className="w-3 h-3" />
                          </button>

                          {!isSelf && u.status !== 'DELETED' && (
                            <button
                              type="button"
                              onClick={() =>
                                setPendingAction({
                                  kind: 'delete',
                                  user: u,
                                  title: `Soft-delete ${u.email}?`,
                                  desc: 'Marks account DELETED and revokes all access while preserving billing and audit records.',
                                  destructive: true,
                                })
                              }
                              className="inline-flex items-center gap-1 px-2 py-1 rounded-md text-rose-600 hover:bg-rose-500/10 cursor-pointer"
                              title="Soft Delete User"
                            >
                              <Trash2 className="w-3 h-3" />
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>

          {totalPages > 1 && (
            <div className="flex items-center justify-between px-4 py-3 border-t border-[#E5E0D5] dark:border-[#232621] text-xs">
              <span className="text-[#484B46] dark:text-[#9B9E94]">
                Page {page + 1} of {totalPages} ({usersQuery.data?.totalElements ?? 0} users)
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

      <ConfirmActionModal
        open={Boolean(pendingAction)}
        title={pendingAction?.title || ''}
        description={pendingAction?.desc || ''}
        confirmLabel="Confirm Action"
        destructive={pendingAction?.destructive}
        requireReason={true}
        isPending={statusMutation.isPending || roleMutation.isPending || deleteMutation.isPending}
        onCancel={() => setPendingAction(null)}
        onConfirm={handleConfirm}
      />
    </AdminLayout>
  )
}
