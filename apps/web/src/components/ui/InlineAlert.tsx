import type { ReactNode } from 'react';
import { AlertCircle, CheckCircle2, Info, AlertTriangle } from 'lucide-react';
import { cn } from '@/lib/cn';

export type AlertTone = 'info' | 'success' | 'warning' | 'danger';

export interface InlineAlertProps {
  tone?: AlertTone;
  title?: string;
  message: string;
  action?: ReactNode;
  className?: string;
}

const borderAccent: Record<AlertTone, string> = {
  info: 'border-l-status-info',
  success: 'border-l-status-success',
  warning: 'border-l-status-warning',
  danger: 'border-l-status-danger',
};

const iconColor: Record<AlertTone, string> = {
  info: 'text-status-info',
  success: 'text-status-success',
  warning: 'text-status-warning',
  danger: 'text-status-danger',
};

const icons = {
  info: Info,
  success: CheckCircle2,
  warning: AlertTriangle,
  danger: AlertCircle,
};

export function InlineAlert({ tone = 'info', title, message, action, className }: InlineAlertProps) {
  const Icon = icons[tone];
  return (
    <div
      role={tone === 'danger' || tone === 'warning' ? 'alert' : 'status'}
      className={cn(
        'flex items-start justify-between gap-3 border border-line border-l-2 bg-subtle px-3 py-2.5 text-[13px] text-ink',
        borderAccent[tone],
        className,
      )}
    >
      <div className="flex items-start gap-2.5 min-w-0">
        <Icon className={cn('h-4 w-4 mt-0.5 shrink-0', iconColor[tone])} aria-hidden="true" />
        <div className="min-w-0">
          {title && <p className="font-medium text-ink">{title}</p>}
          <p className="text-ink">{message}</p>
        </div>
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  );
}

