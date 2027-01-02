import { Client } from '@stomp/stompjs';
import type { PageResponse } from '@/features/questions/questions.api';
import { http } from '@/lib/http';
import { refreshConnectToken } from '@/lib/stomp';

export interface NotificationItem {
  id: string;
  notificationType: string;
  title: string;
  body: string;
  actionUrl: string | null;
  read: boolean;
  readAt: string | null;
  createdAt: string;
}

export const notificationsApi = {
  async list(page = 0, size = 15): Promise<PageResponse<NotificationItem>> {
    return (await http.get<PageResponse<NotificationItem>>('/notifications', { params: { page, size } })).data;
  },
  async unreadCount(): Promise<number> {
    const res = await http.get<{ unreadCount: number }>('/notifications/unread-count');
    return res.data.unreadCount;
  },
  async markRead(id: string): Promise<NotificationItem> {
    return (await http.post<NotificationItem>(`/notifications/${id}/read`)).data;
  },
  async markAllRead(): Promise<void> {
    await http.post('/notifications/read-all');
  },
};

export function createUserNotificationStompClient(params: {
  accessToken: string;
  userId: string;
  onNotification: (item: NotificationItem) => void;
}): Client {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const brokerURL = `${protocol}//${window.location.host}/ws`;

  const client = new Client({
    brokerURL,
    connectHeaders: {
      Authorization: `Bearer ${params.accessToken}`,
    },
    beforeConnect: refreshConnectToken,
    reconnectDelay: 5000,
    heartbeatIncoming: 15000,
    heartbeatOutgoing: 15000,
    onConnect: () => {
      client.subscribe(`/topic/users/${params.userId}/notifications`, (frame) => {
        try {
          params.onNotification(JSON.parse(frame.body) as NotificationItem);
        } catch {
          // Ignore malformed frame
        }
      });
    },
  });

  return client;
}
