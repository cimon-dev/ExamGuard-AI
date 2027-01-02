import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MemoryRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ToastProvider } from '@/components/ui';
import { FirstPasswordPage } from './FirstPasswordPage';
import { ProtectedRoute } from './ProtectedRoute';
import { authApi, type AuthUser } from './auth.api';
import { useAuthStore } from './auth.store';

const user: AuthUser = {
  id: 'u1',
  username: 'sv01',
  email: 'sv01@examguard.local',
  fullName: 'Nguyễn Văn A',
  studentOrStaffCode: null,
  status: 'ACTIVE',
  mustChangePassword: true,
  roles: ['SECURITY'],
  permissions: [],
};

function fill(label: RegExp, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
}

function submitNewPassword(next: string) {
  fill(/^Mật khẩu hiện tại/, 'Cap@123456');
  fill(/^Mật khẩu mới/, next);
  fill(/^Xác nhận mật khẩu mới/, next);
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật mật khẩu' }));
}

describe('First password change', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    useAuthStore.setState({ user, bootstrapped: true });
    render(
      <ToastProvider>
        <MemoryRouter initialEntries={['/account']}>
          <Routes>
            <Route path="/" element={<Navigate to="/account" replace />} />
            <Route path="/login" element={<h1>Đăng nhập</h1>} />
            <Route path="/change-password" element={<FirstPasswordPage />} />
            <Route
              path="/account"
              element={
                <ProtectedRoute>
                  <h1>Tài khoản cá nhân</h1>
                </ProtectedRoute>
              }
            />
          </Routes>
        </MemoryRouter>
      </ToastProvider>,
    );
  });

  afterEach(cleanup);

  it('keeps every page closed until the password is replaced, then opens the account', async () => {
    const change = vi.spyOn(authApi, 'changePassword').mockResolvedValue();
    vi.spyOn(authApi, 'refresh').mockResolvedValue({
      accessToken: 'a2',
      refreshToken: 'r2',
      expiresInSeconds: 900,
      user: { ...user, mustChangePassword: false },
    });
    expect(await screen.findByRole('heading', { name: 'Đặt mật khẩu mới' })).toBeInTheDocument();
    expect(screen.queryByText('Tài khoản cá nhân')).not.toBeInTheDocument();

    submitNewPassword('Cap@123456');
    expect(await screen.findByText('Mật khẩu mới phải khác mật khẩu hiện tại.')).toBeInTheDocument();
    expect(change).not.toHaveBeenCalled();

    submitNewPassword('Rieng@123456');
    expect(await screen.findByRole('heading', { name: 'Tài khoản cá nhân' })).toBeInTheDocument();
    expect(change).toHaveBeenCalledWith({ currentPassword: 'Cap@123456', newPassword: 'Rieng@123456' });
    expect(useAuthStore.getState().user?.mustChangePassword).toBe(false);
  });

  it('asks to sign in again when the new session cannot be fetched', async () => {
    vi.spyOn(authApi, 'changePassword').mockResolvedValue();
    vi.spyOn(authApi, 'refresh').mockRejectedValue(new Error('offline'));
    await screen.findByRole('heading', { name: 'Đặt mật khẩu mới' });
    submitNewPassword('Rieng@123456');
    expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument();
    expect(screen.getByText('Đã đổi mật khẩu. Vui lòng đăng nhập bằng mật khẩu mới.')).toBeInTheDocument();
  });

  it('points at the current password when the server rejects it', async () => {
    vi.spyOn(authApi, 'changePassword').mockRejectedValue({ code: 'AUTH_INVALID_CREDENTIALS', message: 'x', fieldErrors: {} });
    await screen.findByRole('heading', { name: 'Đặt mật khẩu mới' });
    submitNewPassword('Rieng@123456');
    expect(await screen.findByText('Mật khẩu hiện tại không đúng.')).toBeInTheDocument();
  });
});
