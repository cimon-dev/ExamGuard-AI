import type { ReactNode } from 'react';
import { AlertCircle, AlertTriangle, CheckCircle2, Info } from 'lucide-react';
import { cn } from '@/lib/cn';

export type AlertTone = 'info' | 'success' | 'warning' | 'danger';

export interface InlineAlertProps {
  tone?: AlertTone;
  title?: string;
  message: string;
  action?: ReactNode;
  className?: string;
}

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

export function AlertIcon({ tone, className }: { tone: AlertTone; className?: string }) {
  const Icon = icons[tone];
  return <Icon className={cn('h-4 w-4 mt-0.5 shrink-0', iconColor[tone], className)} aria-hidden="true" />;
}

export function InlineAlert({ tone = 'info', title, message, action, className }: InlineAlertProps) {
  return (
    <div
      role={tone === 'danger' || tone === 'warning' ? 'alert' : 'status'}
      className={cn(
        'flex items-start justify-between gap-3 border border-line bg-subtle px-3 py-2.5 text-[13px] text-ink',
        className,
      )}
    >
      <div className="flex items-start gap-2.5 min-w-0">
        <AlertIcon tone={tone} />
        <div className="min-w-0">
          {title && <p className="font-medium text-ink">{title}</p>}
          <p className="text-ink">{message}</p>
        </div>
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  );
}
