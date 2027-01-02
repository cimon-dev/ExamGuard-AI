import type { ReactNode } from 'react';
import { X } from 'lucide-react';
import { cn } from '@/lib/cn';
import { useOverlay } from './useOverlay';

export interface DrawerProps {
  open: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  footer?: ReactNode;
  widthClass?: string;
}

export function Drawer({ open, onClose, title, children, footer, widthClass = 'max-w-[520px]' }: DrawerProps) {
  const panelRef = useOverlay<HTMLElement>(open, onClose);

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-black/30"
      role="presentation"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <aside
        ref={panelRef}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className={cn('ui-drawer outline-none w-full h-full bg-page border-l border-line-strong flex flex-col', widthClass)}
      >
        <div className="h-[52px] px-5 border-b border-line flex items-center justify-between shrink-0">
          <h2 className="text-[15px] font-semibold text-ink truncate">{title}</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng bảng chi tiết"
            className="h-8 w-8 inline-flex items-center justify-center text-muted hover:text-ink hover:bg-hover cursor-pointer transition-colors"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
        <div className="p-5 overflow-y-auto overscroll-contain flex-1">{children}</div>
        {footer && (
          <div className="px-5 py-3 border-t border-line bg-page flex items-center justify-end gap-2 shrink-0">
            {footer}
          </div>
        )}
      </aside>
    </div>
  );
}

