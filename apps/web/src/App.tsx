import { useEffect } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ToastProvider } from '@/components/ui';
import { AuditLogsPage } from '@/features/audit/AuditLogsPage';
import { AccountPage } from '@/features/auth/AccountPage';
import { FirstPasswordPage } from '@/features/auth/FirstPasswordPage';
import { ForgotPasswordPage } from '@/features/auth/ForgotPasswordPage';
import { LoginPage } from '@/features/auth/LoginPage';
import { ProtectedRoute } from '@/features/auth/ProtectedRoute';
import { ResetPasswordPage } from '@/features/auth/ResetPasswordPage';
import { useAuthStore } from '@/features/auth/auth.store';
import { TeacherControlCenterPage } from '@/features/control/TeacherControlCenterPage';
import { UiPreviewPage } from '@/features/dev-preview/UiPreviewPage';
import { ExamDetailPage } from '@/features/exams/ExamDetailPage';
import { ExamsPage } from '@/features/exams/ExamsPage';
import { FaceProfilePage } from '@/features/face/FaceProfilePage';
import { SessionCheckInPage } from '@/features/face/SessionCheckInPage';
import { IncidentsPage } from '@/features/incidents/IncidentsPage';
import { OrganizationPage } from '@/features/organization/OrganizationPage';
import { ProctorMonitorPage } from '@/features/proctoring/ProctorMonitorPage';
import { ProctorSessionsPage } from '@/features/proctoring/ProctorSessionsPage';
import { QuestionsPage } from '@/features/questions/QuestionsPage';
import { ReportsPage } from '@/features/reports/ReportsPage';
import { RolesPage } from '@/features/roles/RolesPage';
import { SessionResultsPage } from '@/features/sessions/SessionResultsPage';
import { SessionsPage } from '@/features/sessions/SessionsPage';
import { AttemptReceiptPage } from '@/features/student/AttemptReceiptPage';
import { AttemptWorkspacePage } from '@/features/student/AttemptWorkspacePage';
import { StudentSessionsPage } from '@/features/student/StudentSessionsPage';
import { SystemSettingsPage } from '@/features/system/SystemSettingsPage';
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
  if (user.permissions.includes('QUESTION_READ')) return <Navigate to="/teacher/questions" replace />;
  if (user.permissions.includes('PROCTORING_READ')) return <Navigate to="/proctor/sessions" replace />;
  if (user.roles.includes('STUDENT')) return <Navigate to="/student/sessions" replace />;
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
      <Route path="/change-password" element={<FirstPasswordPage />} />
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
      <Route
        path="/admin/settings"
        element={
          <ProtectedRoute requiredPermission="SYSTEM_CONFIG">
            <SystemSettingsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/questions"
        element={
          <ProtectedRoute requiredPermission="QUESTION_READ">
            <QuestionsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/exams"
        element={
          <ProtectedRoute requiredPermission="EXAM_CREATE">
            <ExamsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/exams/:id"
        element={
          <ProtectedRoute requiredPermission="EXAM_CREATE">
            <ExamDetailPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/sessions"
        element={
          <ProtectedRoute requiredPermission="SESSION_CREATE">
            <SessionsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/sessions/:sessionId/control"
        element={
          <ProtectedRoute requiredPermission="ATTEMPT_READ">
            <TeacherControlCenterPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/incidents"
        element={
          <ProtectedRoute requiredPermission="PROCTORING_READ">
            <IncidentsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/results/:sessionId"
        element={
          <ProtectedRoute requiredPermission="RESULT_READ">
            <SessionResultsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/reports"
        element={
          <ProtectedRoute requiredPermission="RESULT_READ">
            <ReportsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/teacher/reports/:sessionId"
        element={
          <ProtectedRoute requiredPermission="RESULT_READ">
            <ReportsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/proctor/sessions"
        element={
          <ProtectedRoute requiredPermission="PROCTORING_READ">
            <ProctorSessionsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/proctor/sessions/:sessionId"
        element={
          <ProtectedRoute requiredPermission="PROCTORING_READ">
            <ProctorMonitorPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/student/sessions"
        element={
          <ProtectedRoute>
            <StudentSessionsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/student/face-profile"
        element={
          <ProtectedRoute>
            <FaceProfilePage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/student/sessions/:sessionId/check-in"
        element={
          <ProtectedRoute>
            <SessionCheckInPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/student/attempts/:attemptId"
        element={
          <ProtectedRoute>
            <AttemptWorkspacePage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/student/attempts/:attemptId/receipt"
        element={
          <ProtectedRoute>
            <AttemptReceiptPage />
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
