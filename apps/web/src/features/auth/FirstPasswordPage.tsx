import { Navigate, useNavigate } from 'react-router-dom';
import { Button, InlineAlert, useToast } from '@/components/ui';
import { authTokenStore } from '@/lib/auth-storage';
import { ChangePasswordForm } from './ChangePasswordForm';
import { authApi } from './auth.api';
import { useAuthStore } from './auth.store';

/** Tài khoản do quản trị viên cấp chỉ dùng được sau khi chủ tài khoản tự đặt mật khẩu mới. */
export function FirstPasswordPage() {
  const { user, bootstrapped, setSession, clearLocal, logout } = useAuthStore();
  const { notify } = useToast();
  const navigate = useNavigate();

  if (!bootstrapped) return null;
  if (!user) return <Navigate to="/login" replace />;
  if (!user.mustChangePassword) return <Navigate to="/" replace />;

  const openAccount = async () => {
    try {
      setSession(await authApi.refresh(authTokenStore.getRefreshToken() ?? ''));
      notify('Đã đổi mật khẩu.', 'success');
      navigate('/', { replace: true });
    } catch {
      clearLocal();
      notify('Đã đổi mật khẩu. Vui lòng đăng nhập bằng mật khẩu mới.', 'info');
      navigate('/login', { replace: true });
    }
  };

  return (
    <div className="min-h-screen bg-subtle flex items-center justify-center p-4">
      <div className="w-full max-w-[380px] bg-page border border-line p-6 flex flex-col gap-5">
        <div className="border-b border-line pb-3">
          <h1 className="text-[16px] leading-6 font-semibold text-ink">Đặt mật khẩu mới</h1>
        </div>
        <InlineAlert tone="info" message="Bạn cần thay mật khẩu được cấp trước khi tiếp tục." />
        <ChangePasswordForm onChanged={openAccount} />
        <div className="border-t border-line pt-3">
          <Button variant="ghost" size="row" onClick={() => void logout()}>
            Đăng xuất
          </Button>
        </div>
      </div>
    </div>
  );
}
