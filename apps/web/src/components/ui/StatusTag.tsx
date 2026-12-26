import { cn } from '@/lib/cn';

export type StatusTone = 'neutral' | 'success' | 'warning' | 'danger' | 'info';

export interface StatusTagProps {
  label: string;
  tone?: StatusTone;
  className?: string;
}

const dotClasses: Record<StatusTone, string> = {
  neutral: 'bg-muted',
  success: 'bg-status-success',
  warning: 'bg-status-warning',
  danger: 'bg-status-danger',
  info: 'bg-status-info',
};

const textClasses: Record<StatusTone, string> = {
  neutral: 'text-muted',
  success: 'text-status-success',
  warning: 'text-status-warning',
  danger: 'text-status-danger',
  info: 'text-status-info',
};

export function StatusTag({ label, tone = 'neutral', className }: StatusTagProps) {
  return (
    <span className={cn('inline-flex items-center gap-1.5 text-[13px] font-medium', textClasses[tone], className)}>
      <span className={cn('inline-block h-[7px] w-[7px] shrink-0', dotClasses[tone])} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}

