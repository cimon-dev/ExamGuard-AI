import { useEffect } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ToastProvider } from '@/components/ui';
import { AuditLogsPage } from '@/features/audit/AuditLogsPage';
import { AccountPage } from '@/features/auth/AccountPage';
import { ForgotPasswordPage } from '@/features/auth/ForgotPasswordPage';
import { LoginPage } from '@/features/auth/LoginPage';
import { ProtectedRoute } from '@/features/auth/ProtectedRoute';
import { ResetPasswordPage } from '@/features/auth/ResetPasswordPage';
import { useAuthStore } from '@/features/auth/auth.store';
import { UiPreviewPage } from '@/features/dev-preview/UiPreviewPage';
import { OrganizationPage } from '@/features/organization/OrganizationPage';
import { RolesPage } from '@/features/roles/RolesPage';
import { UsersPage } from '@/features/users/UsersPage';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
});

function RootRedirect() {
  const { user, bootstrapped } = useAuthStore();
  if (!bootstrapped) return null;
  if (!user) return <Navigate to="/login" replace />;
  if (user.permissions.includes('USER_READ')) return <Navigate to="/admin/users" replace />;
  return <Navigate to="/account" replace />;
}

function AppRoutes() {
  const bootstrap = useAuthStore((s) => s.bootstrap);

  useEffect(() => {
    void bootstrap();
  }, [bootstrap]);

  return (
    <Routes>
      <Route path="/" element={<RootRedirect />} />
      <Route path="/login" element={<LoginPage />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/reset-password" element={<ResetPasswordPage />} />
      <Route
        path="/account"
        element={
          <ProtectedRoute>
            <AccountPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin/users"
        element={
          <ProtectedRoute requiredPermission="USER_READ">
            <UsersPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin/roles"
        element={
          <ProtectedRoute requiredPermission="ROLE_READ">
            <RolesPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin/organization"
        element={
          <ProtectedRoute requiredPermission="ORG_READ">
            <OrganizationPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin/audit-logs"
        element={
          <ProtectedRoute requiredPermission="AUDIT_READ">
            <AuditLogsPage />
          </ProtectedRoute>
        }
      />
      {import.meta.env.DEV && <Route path="/dev/ui-preview" element={<UiPreviewPage />} />}
      <Route path="*" element={<RootRedirect />} />
    </Routes>
  );
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <BrowserRouter>
          <AppRoutes />
        </BrowserRouter>
      </ToastProvider>
    </QueryClientProvider>
  );
}

export default App;
