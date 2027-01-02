import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bell, CheckCheck } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { authTokenStore } from '@/lib/auth-storage';
import { formatDateTime } from '@/lib/format';
import {
  createUserNotificationStompClient,
  notificationsApi,
  type NotificationItem,
} from './notifications.api';

export function NotificationBell() {
  const user = useAuthStore((s) => s.user);
  const accessToken = authTokenStore.getAccessToken();
  const queryClient = useQueryClient();
  const navigate = useNavigate();

  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);

  const unreadQuery = useQuery({
    queryKey: ['notifications-unread'],
    queryFn: () => notificationsApi.unreadCount(),
    enabled: Boolean(user),
    refetchInterval: 30_000,
  });

  const listQuery = useQuery({
    queryKey: ['notifications-list'],
    queryFn: () => notificationsApi.list(0, 15),
    enabled: Boolean(user) && open,
  });

  const markReadMutation = useMutation({
    mutationFn: (id: string) => notificationsApi.markRead(id),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications-unread'] });
      void queryClient.invalidateQueries({ queryKey: ['notifications-list'] });
    },
  });

  const markAllMutation = useMutation({
    mutationFn: () => notificationsApi.markAllRead(),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications-unread'] });
      void queryClient.invalidateQueries({ queryKey: ['notifications-list'] });
    },
  });

  // Live WS subscription for in-app notifications
  useEffect(() => {
    if (!user?.id || !accessToken) return;
    const client = createUserNotificationStompClient({
      accessToken,
      userId: user.id,
      onNotification: () => {
        void queryClient.invalidateQueries({ queryKey: ['notifications-unread'] });
        void queryClient.invalidateQueries({ queryKey: ['notifications-list'] });
      },
    });
    client.activate();
    return () => {
      void client.deactivate();
    };
  }, [user?.id, accessToken, queryClient]);

  // Close dropdown on outside click or Escape
  useEffect(() => {
    if (!open) return;
    const onDocClick = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('mousedown', onDocClick);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDocClick);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  if (!user) return null;

  const unread = unreadQuery.data ?? 0;
  const items = listQuery.data?.items ?? [];

  const handleOpenItem = (item: NotificationItem) => {
    if (!item.read) {
      markReadMutation.mutate(item.id);
    }
    setOpen(false);
    if (item.actionUrl) {
      navigate(item.actionUrl);
    }
  };

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        aria-label="Thông báo"
        aria-expanded={open}
        onClick={() => setOpen((v) => !v)}
        className="relative inline-flex h-8 w-8 items-center justify-center text-muted hover:bg-hover hover:text-ink cursor-pointer transition-colors"
      >
        <Bell className="h-4 w-4" aria-hidden="true" />
        {unread > 0 ? (
          <span
            data-testid="notification-unread-badge"
            className="absolute -right-0.5 -top-0.5 min-w-[16px] h-4 px-1 bg-primary text-white text-[10px] font-semibold leading-4 text-center tabular-nums"
          >
            {unread > 99 ? '99+' : unread}
          </span>
        ) : null}
      </button>

      {open ? (
        <div
          role="dialog"
          aria-label="Danh sách thông báo"
          className="fixed inset-x-2 top-[56px] sm:absolute sm:inset-x-auto sm:right-0 sm:top-full sm:mt-2 sm:w-[360px] z-50 border border-line-strong bg-page"
        >
          <div className="flex items-center justify-between border-b border-line px-3 py-2.5">
            <span className="text-[13px] font-semibold text-ink">Thông báo</span>
            {unread > 0 ? (
              <Button
                variant="ghost"
                size="sm"
                loading={markAllMutation.isPending}
                onClick={() => markAllMutation.mutate()}
              >
                <CheckCheck className="h-4 w-4" aria-hidden="true" />
                <span>Đọc tất cả</span>
              </Button>
            ) : null}
          </div>

          <div className="max-h-96 overflow-y-auto divide-y divide-line">
            {listQuery.isLoading ? (
              <div className="px-3 py-6 text-center text-[12px] text-muted">Đang tải thông báo...</div>
            ) : listQuery.isError ? (
              <div className="px-3 py-6 flex flex-col items-center gap-2 text-center text-[12px] text-muted">
                <span>Không tải được thông báo.</span>
                <Button variant="secondary" size="row" onClick={() => void listQuery.refetch()}>
                  Thử lại
                </Button>
              </div>
            ) : items.length === 0 ? (
              <div className="px-3 py-6 text-center text-[12px] text-muted">Chưa có thông báo nào.</div>
            ) : (
              items.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => handleOpenItem(item)}
                  className={`w-full text-left px-3 py-2.5 focus-inset hover:bg-hover cursor-pointer transition-colors ${
                    item.read ? 'bg-page' : 'bg-subtle'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <span className={`text-[13px] ${item.read ? 'font-normal text-ink' : 'font-medium text-ink'}`}>
                      {item.title}
                    </span>
                    {!item.read ? <span className="mt-1.5 h-2 w-2 shrink-0 bg-primary" aria-label="Chưa đọc" /> : null}
                  </div>
                  <p className="mt-0.5 text-[12px] text-muted line-clamp-2">{item.body}</p>
                  <div className="mt-1 text-[12px] leading-4 text-muted tabular-nums">
                    {formatDateTime(item.createdAt)}
                  </div>
                </button>
              ))
            )}
          </div>
        </div>
      ) : null}
    </div>
  );
}

