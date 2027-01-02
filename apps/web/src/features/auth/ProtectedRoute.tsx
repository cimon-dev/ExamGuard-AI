import type { ReactNode } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { LoadingState, PermissionDeniedState } from '@/components/ui';
import { useAuthStore } from './auth.store';

interface ProtectedRouteProps {
  requiredPermission?: string;
  children: ReactNode;
}

export function ProtectedRoute({ requiredPermission, children }: ProtectedRouteProps) {
  const { user, bootstrapped } = useAuthStore();
  const navigate = useNavigate();

  if (!bootstrapped) {
    return (
      <div className="min-h-screen bg-page p-6 flex items-center justify-center">
        <div className="w-full max-w-sm">
          <LoadingState message="Đang kiểm tra phiên đăng nhập..." />
        </div>
      </div>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace />;
  }

  if (user.mustChangePassword) {
    return <Navigate to="/change-password" replace />;
  }

  if (requiredPermission && !user.permissions.includes(requiredPermission)) {
    return (
      <div className="min-h-screen bg-page p-6 flex items-center justify-center">
        <div className="w-full max-w-md">
          <PermissionDeniedState onBack={() => navigate('/')} />
        </div>
      </div>
    );
  }

  return <>{children}</>;
}

