import type { Client } from '@stomp/stompjs';
import { authTokenStore } from './auth-storage';

/** Mỗi lần nối lại phải dùng mã truy cập hiện tại; mã lúc mở trang chỉ sống 15 phút. */
export function refreshConnectToken(client: Client): void {
  const token = authTokenStore.getAccessToken();
  if (token) client.connectHeaders = { Authorization: `Bearer ${token}` };
}
