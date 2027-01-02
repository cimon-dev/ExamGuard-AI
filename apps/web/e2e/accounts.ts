import { expect, type APIRequestContext } from '@playwright/test';

/** Mật khẩu quản trị viên cấp khi tạo tài khoản; chủ tài khoản phải thay ở lần đăng nhập đầu. */
export const ISSUED_PASSWORD = 'Issued@123456';

/** Làm thay bước đăng nhập đầu tiên của chủ tài khoản: đổi mật khẩu được cấp thành mật khẩu riêng. */
export async function setOwnPassword(
  request: APIRequestContext,
  baseUrl: string,
  username: string,
  ownPassword: string,
): Promise<void> {
  const login = await request.post(`${baseUrl}/api/v1/auth/login`, {
    data: { username, password: ISSUED_PASSWORD, deviceFingerprint: 'pw-first-sign-in' },
  });
  expect(login.status()).toBe(200);
  const { accessToken } = (await login.json()) as { accessToken: string };
  const change = await request.post(`${baseUrl}/api/v1/auth/change-password`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    data: { currentPassword: ISSUED_PASSWORD, newPassword: ownPassword },
  });
  expect(change.ok()).toBe(true);
}
