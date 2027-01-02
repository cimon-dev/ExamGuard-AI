import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

export type StatusTone = 'neutral' | 'success' | 'warning' | 'danger' | 'info';

export interface StatusTagProps {
  label: ReactNode;
  tone?: StatusTone;
  className?: string;
}

const dotClasses: Record<StatusTone, string> = {
  neutral: 'bg-line-strong',
  success: 'bg-status-success',
  warning: 'bg-status-warning',
  danger: 'bg-status-danger',
  info: 'bg-status-info',
};

// Chấm mang màu, chữ mang nghĩa; chỉ trạng thái nghiêm trọng mới tô đỏ cả chữ.
const textClasses: Record<StatusTone, string> = {
  neutral: 'text-muted',
  success: 'text-ink',
  warning: 'text-ink',
  danger: 'text-status-danger',
  info: 'text-ink',
};

export function StatusTag({ label, tone = 'neutral', className }: StatusTagProps) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-2 text-[13px] whitespace-nowrap align-middle',
        textClasses[tone],
        className,
      )}
    >
      <span className={cn('inline-block h-2 w-2 shrink-0', dotClasses[tone])} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}
