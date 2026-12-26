import { useEffect, useState, type ReactNode } from 'react';
import { NavLink } from 'react-router-dom';
import { cn } from '@/lib/cn';
import { OfflineBanner } from '@/components/ui';

export interface NavItem {
  to: string;
  label: string;
  icon?: ReactNode;
}

export interface AppShellProps {
  brandName?: string;
  navItems: NavItem[];
  headerRight?: ReactNode;
  pageTitle?: string;
  pageActions?: ReactNode;
  children: ReactNode;
}

export function AppShell({
  brandName = 'ExamGuard AI',
  navItems,
  headerRight,
  pageTitle,
  pageActions,
  children,
}: AppShellProps) {
  const [isOffline, setIsOffline] = useState<boolean>(
    typeof navigator !== 'undefined' ? !navigator.onLine : false,
  );

  useEffect(() => {
    const goOffline = () => setIsOffline(true);
    const goOnline = () => setIsOffline(false);
    window.addEventListener('offline', goOffline);
    window.addEventListener('online', goOnline);
    return () => {
      window.removeEventListener('offline', goOffline);
      window.removeEventListener('online', goOnline);
    };
  }, []);

  return (
    <div className="min-h-screen bg-page text-ink flex">
      <aside className="w-[240px] shrink-0 border-r border-line bg-subtle flex flex-col">
        <div className="h-[52px] px-4 border-b border-line flex items-center">
          <span className="text-[15px] font-semibold tracking-tight text-ink">{brandName}</span>
        </div>
        <nav aria-label="Điều hướng chính" className="flex-1 py-2 flex flex-col">
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end
              className={({ isActive }) =>
                cn(
                  'h-[40px] px-4 flex items-center gap-2.5 text-[14px] border-l-2 transition-colors',
                  isActive
                    ? 'border-l-primary bg-page text-primary font-medium'
                    : 'border-l-transparent text-ink hover:bg-hover',
                )
              }
            >
              {item.icon && <span className="shrink-0">{item.icon}</span>}
              <span className="truncate">{item.label}</span>
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="flex-1 min-w-0 flex flex-col">
        <header className="h-[52px] px-6 border-b border-line bg-page flex items-center justify-between gap-4 shrink-0">
          <div className="min-w-0">
            {pageTitle && <h1 className="text-[16px] font-semibold text-ink truncate">{pageTitle}</h1>}
          </div>
          <div className="flex items-center gap-2 shrink-0">
            {pageActions}
            {headerRight}
          </div>
        </header>

        {isOffline && <OfflineBanner />}

        <main className="flex-1 p-5 min-w-0">{children}</main>
      </div>
    </div>
  );
}

