import { createContext, useContext } from 'react'

export interface NotificationSyncContextValue {
  unreadCount: number
  refreshUnreadCount: () => Promise<void>
  decrementUnreadCount: () => void
  setUnreadCount: (next: number) => void
}

export const NotificationSyncContext = createContext<NotificationSyncContextValue | null>(null)

export function useNotificationSync(): NotificationSyncContextValue {
  const ctx = useContext(NotificationSyncContext)
  if (!ctx) {
    return {
      unreadCount: 0,
      refreshUnreadCount: async () => {},
      decrementUnreadCount: () => {},
      setUnreadCount: () => {},
    }
  }
  return ctx
}
