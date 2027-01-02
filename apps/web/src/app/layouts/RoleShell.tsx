import type { ReactNode } from 'react';
import { AlertTriangle, BarChart3, BookOpen, Building2, CalendarClock, ClipboardList, Eye, FileCheck, FileText, LogOut, ScanFace, Settings, ShieldCheck, UserCircle, Users } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { AppShell, type NavItem } from '@/app/layouts/AppShell';
import { Button } from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { NotificationBell } from '@/features/notifications/NotificationBell';

interface RoleShellProps {
  pageTitle: string;
  titleMeta?: string;
  back?: string;
  pageActions?: ReactNode;
  children: ReactNode;
}

export function RoleShell({ pageTitle, titleMeta, back, pageActions, children }: RoleShellProps) {
  const { user, logout } = useAuthStore();
  const navigate = useNavigate();

  const navItems: NavItem[] = [];
  if (user?.permissions.includes('USER_READ')) {
    navItems.push({ to: '/admin/users', label: 'Tài khoản', icon: <Users className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('ROLE_READ')) {
    navItems.push({ to: '/admin/roles', label: 'Phân quyền', icon: <ShieldCheck className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('ORG_READ')) {
    navItems.push({ to: '/admin/organization', label: 'Khoa / Môn / Lớp', icon: <Building2 className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('AUDIT_READ')) {
    navItems.push({ to: '/admin/audit-logs', label: 'Nhật ký hệ thống', icon: <FileText className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('SYSTEM_CONFIG')) {
    navItems.push({ to: '/admin/settings', label: 'Cấu hình hệ thống', icon: <Settings className="h-4 w-4" aria-hidden="true" /> });
  }

  const adminItemCount = navItems.length;
  if (user?.permissions.includes('QUESTION_READ')) {
    navItems.push({ to: '/teacher/questions', label: 'Ngân hàng câu hỏi', icon: <BookOpen className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('EXAM_CREATE') || user?.permissions.includes('EXAM_PUBLISH')) {
    navItems.push({ to: '/teacher/exams', label: 'Đề thi', icon: <ClipboardList className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('SESSION_CREATE') || user?.permissions.includes('SESSION_START')) {
    navItems.push({ to: '/teacher/sessions', label: 'Ca thi', icon: <CalendarClock className="h-4 w-4" aria-hidden="true" />, activePrefixes: ['/teacher/results'] });
  }
  if (user?.permissions.includes('PROCTORING_READ')) {
    navItems.push({ to: '/proctor/sessions', label: 'Giám sát', icon: <Eye className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('INCIDENT_ASSIGN') || user?.permissions.includes('INCIDENT_RESOLVE')) {
    navItems.push({ to: '/teacher/incidents', label: 'Sự cố', icon: <AlertTriangle className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.permissions.includes('RESULT_READ')) {
    navItems.push({ to: '/teacher/reports', label: 'Báo cáo', icon: <BarChart3 className="h-4 w-4" aria-hidden="true" /> });
  }
  if (user?.roles.includes('STUDENT')) {
    navItems.push({ to: '/student/sessions', label: 'Ca thi của tôi', icon: <FileCheck className="h-4 w-4" aria-hidden="true" />, activePrefixes: ['/student/attempts'] });
    navItems.push({ to: '/student/face-profile', label: 'Khuôn mặt mẫu', icon: <ScanFace className="h-4 w-4" aria-hidden="true" /> });
  }
  const firstExamItem = navItems[adminItemCount];
  if (adminItemCount > 0 && firstExamItem) {
    firstExamItem.dividerBefore = true;
  }
  navItems.push({ to: '/account', label: 'Tài khoản cá nhân', icon: <UserCircle className="h-4 w-4" aria-hidden="true" />, pinBottom: true });

  const handleLogout = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  return (
    <AppShell
      navItems={navItems}
      pageTitle={pageTitle}
      titleMeta={titleMeta}
      back={back}
      pageActions={pageActions}
      headerRight={
        user ? (
          <div className="flex items-center gap-2 md:gap-3 lg:pl-3 lg:border-l border-line">
            <NotificationBell />
            <span className="hidden md:inline max-w-[160px] truncate text-[13px] text-muted">{user.fullName}</span>
            <Button variant="ghost" size="sm" className="px-2" onClick={() => void handleLogout()}>
              <LogOut className="h-4 w-4" aria-hidden="true" />
              <span className="sr-only md:not-sr-only">Đăng xuất</span>
            </Button>
          </div>
        ) : null
      }
    >
      {children}
    </AppShell>
  );
}

