import { Fragment, useEffect, useState, type ReactNode } from 'react';
import { ArrowLeft, Menu } from 'lucide-react';
import { Link, useLocation } from 'react-router-dom';
import { cn } from '@/lib/cn';
import { OfflineBanner } from '@/components/ui';

export interface NavItem {
  to: string;
  label: string;
  icon?: ReactNode;
  /** Các đường dẫn khác cũng thuộc mục này, ví dụ trang kết quả thuộc "Ca thi". */
  activePrefixes?: string[];
  dividerBefore?: boolean;
  pinBottom?: boolean;
}

export interface AppShellProps {
  brandName?: string;
  navItems: NavItem[];
  headerRight?: ReactNode;
  pageTitle?: string;
  /** Tên phụ hiện mờ cạnh tiêu đề, ví dụ tên ca thi. */
  titleMeta?: string;
  /** Đường dẫn trang danh sách; có giá trị thì hiện nút quay lại trước tiêu đề. */
  back?: string;
  pageActions?: ReactNode;
  children: ReactNode;
}

function isWithin(pathname: string, prefix: string): boolean {
  return pathname === prefix || pathname.startsWith(`${prefix}/`);
}

export function AppShell({
  brandName = 'ExamGuard AI',
  navItems,
  headerRight,
  pageTitle,
  titleMeta,
  back,
  pageActions,
  children,
}: AppShellProps) {
  const { pathname } = useLocation();
  const [navOpen, setNavOpen] = useState(false);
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

  useEffect(() => {
    if (!navOpen) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setNavOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [navOpen]);

  return (
    <div className="min-h-screen bg-page text-ink flex">
      {navOpen && (
        <div className="fixed inset-0 z-40 bg-black/30 lg:hidden" role="presentation" onClick={() => setNavOpen(false)} />
      )}

      <aside
        className={cn(
          'w-[240px] shrink-0 flex-col border-r border-line bg-subtle lg:flex lg:sticky lg:top-0 lg:h-screen',
          navOpen ? 'flex fixed inset-y-0 left-0 z-50' : 'hidden',
        )}
      >
        <div className="h-[52px] px-4 border-b border-line flex items-center shrink-0">
          <span className="text-[15px] font-semibold text-ink">{brandName}</span>
        </div>
        <nav aria-label="Điều hướng chính" className="flex-1 min-h-0 overflow-y-auto py-2 flex flex-col">
          {navItems.map((item) => {
            const isActive = [item.to, ...(item.activePrefixes ?? [])].some((prefix) => isWithin(pathname, prefix));
            return (
              <Fragment key={item.to}>
                {item.dividerBefore && <div className="my-2 border-t border-line shrink-0" role="presentation" />}
                <Link
                  to={item.to}
                  aria-current={isActive ? 'page' : undefined}
                  onClick={() => setNavOpen(false)}
                  className={cn(
                    'focus-inset h-[40px] shrink-0 px-4 flex items-center gap-3 text-[14px] border-l-2 transition-colors',
                    isActive
                      ? 'border-l-primary bg-page text-primary font-medium'
                      : 'border-l-transparent text-ink hover:bg-hover',
                    item.pinBottom && 'mt-auto',
                  )}
                >
                  {item.icon && <span className={cn('shrink-0', !isActive && 'text-muted')}>{item.icon}</span>}
                  <span className="truncate">{item.label}</span>
                </Link>
              </Fragment>
            );
          })}
        </nav>
      </aside>

      <div className="flex-1 min-w-0 flex flex-col">
        <header className="lg:sticky lg:top-0 lg:z-30 min-h-[52px] shrink-0 px-4 lg:px-5 border-b border-line bg-page flex flex-wrap lg:flex-nowrap items-center gap-x-3">
          <button
            type="button"
            aria-label="Mở menu"
            aria-expanded={navOpen}
            onClick={() => setNavOpen(true)}
            className="lg:hidden -ml-2 h-9 w-9 inline-flex items-center justify-center text-ink hover:bg-hover cursor-pointer transition-colors"
          >
            <Menu className="h-[18px] w-[18px]" aria-hidden="true" />
          </button>
          {back && (
            <Link
              to={back}
              aria-label="Quay lại"
              className="-ml-2 h-8 w-8 shrink-0 inline-flex items-center justify-center text-muted hover:text-ink hover:bg-hover transition-colors"
            >
              <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            </Link>
          )}
          <div className="flex-1 min-w-0 h-[51px] flex items-center gap-3">
            {pageTitle && <h1 className="text-[16px] font-semibold text-ink truncate">{pageTitle}</h1>}
            {titleMeta && <span className="hidden sm:block min-w-0 text-[13px] text-muted truncate">{titleMeta}</span>}
          </div>
          {pageActions && (
            <div className="order-last w-full pb-2 flex flex-wrap items-center gap-2 lg:order-none lg:w-auto lg:pb-0 lg:flex-nowrap lg:shrink-0">
              {pageActions}
            </div>
          )}
          {headerRight && <div className="flex items-center shrink-0">{headerRight}</div>}
        </header>

        {isOffline && <OfflineBanner />}

        <main className="flex-1 p-4 lg:p-5 min-w-0">{children}</main>
      </div>
    </div>
  );
}
