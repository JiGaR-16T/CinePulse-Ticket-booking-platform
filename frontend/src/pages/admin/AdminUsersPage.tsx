import { useCallback, useState } from 'react'
import { changeAdminUserRole, listAdminUsers, updateAdminUserStatus } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { Button } from '../../components/ui/Button'
import { Drawer } from '../../components/ui/Drawer'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  ConfirmDialog,
  KeyValueList,
  StatusBadge,
  can,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminUserSummaryDto, ApiError, UserRole } from '../../types'

export function AdminUsersPage() {
  const { user: currentUser } = useAuth()
  const { showToast } = useToast()

  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { search: '', role: '', isActive: '' },
  })

  const [detailUser, setDetailUser] = useState<AdminUserSummaryDto | null>(null)
  const [statusTarget, setStatusTarget] = useState<AdminUserSummaryDto | null>(null)
  const [statusLoading, setStatusLoading] = useState(false)
  const [statusError, setStatusError] = useState<string | null>(null)

  const [roleTarget, setRoleTarget] = useState<AdminUserSummaryDto | null>(null)
  const [nextRole, setNextRole] = useState<UserRole>('USER')
  const [roleReason, setRoleReason] = useState('')
  const [roleSubmitting, setRoleSubmitting] = useState(false)
  const [roleError, setRoleError] = useState<ApiError | string | null>(null)

  const usersState = useAsync(
    useCallback(
      (signal) =>
        listAdminUsers(
          {
            search: filters.search?.trim() || undefined,
            role: filters.role || undefined,
            isActive:
              filters.isActive === 'true'
                ? true
                : filters.isActive === 'false'
                  ? false
                  : undefined,
            page,
            size,
          },
          signal,
        ),
      [filters.isActive, filters.role, filters.search, page, size],
    ),
    [filters.isActive, filters.role, filters.search, page, size],
  )

  const openRoleDialog = (target: AdminUserSummaryDto) => {
    setRoleTarget(target)
    setNextRole(target.role === 'ADMIN' ? 'USER' : 'ADMIN')
    setRoleReason('')
    setRoleError(null)
  }

  const handleConfirmStatusChange = async () => {
    if (!statusTarget) return
    setStatusLoading(true)
    setStatusError(null)
    try {
      const updated = await updateAdminUserStatus(statusTarget.userId, {
        isActive: !statusTarget.isActive,
      })
      showToast({
        title: updated.isActive ? 'User activated' : 'User deactivated',
        description: `${updated.email} (authz v${updated.authzVersion})`,
        variant: 'success',
      })
      setStatusTarget(null)
      if (detailUser?.userId === updated.userId) {
        setDetailUser((prev) =>
          prev
            ? {
                ...prev,
                isActive: updated.isActive,
                authzVersion: updated.authzVersion,
                updatedAt: updated.updatedAt,
              }
            : null,
        )
      }
      usersState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setStatusError(formatAdminConflictMessage(apiErr, 'user'))
    } finally {
      setStatusLoading(false)
    }
  }

  const handleSubmitRoleChange = async () => {
    if (!roleTarget) return
    if (roleTarget.userId === currentUser?.userId) {
      setRoleError('Administrators cannot modify their own role.')
      return
    }
    setRoleSubmitting(true)
    setRoleError(null)
    try {
      const res = await changeAdminUserRole(roleTarget.userId, {
        roleName: nextRole,
        reason: roleReason.trim() || undefined,
      })
      showToast({
        title: 'User role updated',
        description: `${res.email}: ${res.previousRole} -> ${res.role} (authz v${res.authzVersion})`,
        variant: 'success',
      })
      setRoleTarget(null)
      if (detailUser?.userId === res.userId) {
        setDetailUser((prev) =>
          prev
            ? {
                ...prev,
                role: res.role,
                authzVersion: res.authzVersion,
                updatedAt: res.updatedAt,
              }
            : null,
        )
      }
      usersState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setRoleError(formatAdminConflictMessage(apiErr))
    } finally {
      setRoleSubmitting(false)
    }
  }

  const columns: AdminColumn<AdminUserSummaryDto>[] = [
    {
      key: 'user',
      header: 'User',
      sortable: true,
      sortValue: (row) => row.email,
      cell: (row) => (
        <div className="min-w-[160px]">
          <p className="font-semibold text-text-primary">{row.name}</p>
          <p className="text-xs text-text-secondary">{row.email}</p>
        </div>
      ),
    },
    {
      key: 'role',
      header: 'Role',
      sortable: true,
      sortValue: (row) => row.role,
      cell: (row) => (
        <StatusBadge
          label={row.role}
          variant={row.role === 'ADMIN' ? 'crimson' : 'info'}
        />
      ),
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.isActive,
      cell: (row) => <StatusBadge active={row.isActive} />,
    },
    {
      key: 'delivery',
      header: 'Messaging',
      cell: (row) => (
        <div className="text-xs text-text-secondary">
          <p>{row.ticketMode}</p>
          <p>{row.whatsappOptIn ? 'WA Opt-In' : 'WA Off'}</p>
        </div>
      ),
    },
    {
      key: 'authz',
      header: 'Authz Ver',
      align: 'right',
      cell: (row) => <span className="font-mono text-xs">v{row.authzVersion}</span>,
    },
    {
      key: 'created',
      header: 'Joined (UTC)',
      cell: (row) => (
        <span className="text-xs text-text-secondary">{formatUtcInstant(row.createdAt, 'UTC')}</span>
      ),
    },
  ]

  const hasActiveFilters = Boolean(filters.search || filters.role || filters.isActive)

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">User Management</h1>
        <p className="text-sm text-text-secondary">
          Inspect accounts, toggle active status, and auditably promote or demote roles
        </p>
      </div>

      <AdminToolbar
        search={filters.search ?? ''}
        onSearchChange={(val) => setFilter('search', val)}
        searchPlaceholder="Search name or email…"
        searchLabel="Search users"
        hasActiveFilters={hasActiveFilters}
        onReset={resetFilters}
      >
        <div className="w-full sm:w-36">
          <label htmlFor="users-role-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Role
          </label>
          <Select
            id="users-role-filter"
            value={filters.role ?? ''}
            onChange={(e) => setFilter('role', e.target.value)}
          >
            <option value="">All Roles</option>
            <option value="ADMIN">ADMIN</option>
            <option value="USER">USER</option>
          </Select>
        </div>
        <div className="w-full sm:w-40">
          <label htmlFor="users-active-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Account Status
          </label>
          <Select
            id="users-active-filter"
            value={filters.isActive ?? ''}
            onChange={(e) => setFilter('isActive', e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="true">Active</option>
            <option value="false">Inactive</option>
          </Select>
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Registered user accounts"
        columns={columns}
        rows={usersState.data?.content ?? []}
        getRowKey={(row) => row.userId}
        loading={usersState.loading}
        error={usersState.error}
        onRetry={usersState.refetch}
        page={usersState.data?.page ?? page}
        totalPages={usersState.data?.totalPages ?? 1}
        totalElements={usersState.data?.totalElements}
        onPageChange={setPage}
        onRowClick={(row) => setDetailUser(row)}
        renderActions={(row) => {
          const isSelf = row.userId === currentUser?.userId
          const canManage = can('users:manage', currentUser?.role)
          return (
            <>
              <Button size="sm" variant="ghost" onClick={() => setDetailUser(row)}>
                Details
              </Button>
              <Button
                size="sm"
                variant="secondary"
                disabled={isSelf || !canManage}
                title={isSelf ? 'You cannot modify your own active status' : undefined}
                onClick={() => {
                  setStatusTarget(row)
                  setStatusError(null)
                }}
              >
                {row.isActive ? 'Deactivate' : 'Activate'}
              </Button>
              <Button
                size="sm"
                variant="secondary"
                disabled={isSelf || !canManage}
                title={isSelf ? 'You cannot modify your own role' : undefined}
                onClick={() => openRoleDialog(row)}
              >
                Change Role
              </Button>
            </>
          )
        }}
      />

      <Drawer
        open={Boolean(detailUser)}
        onClose={() => setDetailUser(null)}
        title="User Account Details"
        side="right"
      >
        {detailUser && (
          <div className="space-y-4">
            <KeyValueList
              columns={1}
              items={[
                { label: 'User ID', value: String(detailUser.userId) },
                { label: 'Name', value: detailUser.name },
                { label: 'Email', value: detailUser.email },
                { label: 'Phone', value: detailUser.phone || '—' },
                { label: 'Role', value: detailUser.role },
                { label: 'Active Status', value: detailUser.isActive ? 'Active' : 'Inactive' },
                { label: 'Authz Version', value: `v${detailUser.authzVersion}` },
                { label: 'Ticket Delivery Mode', value: detailUser.ticketMode },
                {
                  label: 'WhatsApp Opt-In',
                  value: detailUser.whatsappOptIn ? 'Opted In' : 'Not Opted In',
                },
                { label: 'Created (UTC)', value: formatUtcInstant(detailUser.createdAt, 'UTC') },
                { label: 'Updated (UTC)', value: formatUtcInstant(detailUser.updatedAt, 'UTC') },
              ]}
            />
            {detailUser.userId === currentUser?.userId && (
              <p className="rounded-lg border border-border bg-canvas px-3 py-2 text-xs text-text-secondary">
                This is your current administrator session. Self status or role modifications are
                blocked by security policy.
              </p>
            )}
          </div>
        )}
      </Drawer>

      <ConfirmDialog
        open={Boolean(statusTarget)}
        onClose={() => !statusLoading && setStatusTarget(null)}
        onConfirm={handleConfirmStatusChange}
        title={statusTarget?.isActive ? 'Deactivate User Account?' : 'Activate User Account?'}
        description={
          statusTarget
            ? `${statusTarget.isActive ? 'Deactivate' : 'Reactivate'} ${statusTarget.name} (${statusTarget.email})?`
            : ''
        }
        consequence="Changing active status immediately bumps users.authz_version, clears cached authorization, revokes refresh tokens, and records ADMIN_USER_STATUS_CHANGE in audit_logs."
        confirmLabel={statusTarget?.isActive ? 'Deactivate' : 'Activate'}
        variant={statusTarget?.isActive ? 'danger' : 'primary'}
        loading={statusLoading}
        error={statusError}
      />

      <AdminFormDialog
        open={Boolean(roleTarget)}
        onClose={() => !roleSubmitting && setRoleTarget(null)}
        onSubmit={handleSubmitRoleChange}
        title={roleTarget ? `Change Role — ${roleTarget.email}` : 'Change User Role'}
        submitLabel="Update Role"
        submitting={roleSubmitting}
        error={roleError}
        size="sm"
      >
        <FormField label="Target Role" htmlFor="user-role-select" required>
          <Select
            id="user-role-select"
            value={nextRole}
            onChange={(e) => setNextRole(e.target.value as UserRole)}
          >
            <option value="USER">USER</option>
            <option value="ADMIN">ADMIN</option>
          </Select>
        </FormField>

        <FormField
          label="Audit Reason (optional)"
          htmlFor="user-role-reason"
          hint="Recorded in audit_logs alongside ADMIN_USER_ROLE_CHANGE."
        >
          <Input
            id="user-role-reason"
            value={roleReason}
            onChange={(e) => setRoleReason(e.target.value)}
            placeholder="e.g. Ops supervisor onboarding"
            maxLength={200}
          />
        </FormField>

        <p className="rounded-lg border border-border bg-canvas px-3 py-2 text-xs text-text-secondary">
          Role updates execute via dedicated role-manager privilege (fn_admin_change_user_role),
          protecting the last active administrator and immediately invalidating the target user&apos;s
          active sessions.
        </p>
      </AdminFormDialog>
    </div>
  )
}

export default AdminUsersPage
