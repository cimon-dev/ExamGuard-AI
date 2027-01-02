import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

export interface SummaryItem {
  label: string;
  value: ReactNode;
  /** Tô đỏ khi giá trị lớn hơn 0; chỉ dùng cho việc cần xử lý ngay. */
  alert?: boolean;
}

export interface SummaryStripProps {
  items: SummaryItem[];
  end?: ReactNode;
  className?: string;
}

export function SummaryStrip({ items, end, className }: SummaryStripProps) {
  return (
    <div className={cn('flex flex-wrap items-center justify-between gap-3 border-b border-line pb-3', className)}>
      <dl className="flex flex-wrap items-center gap-y-2 text-[13px]">
        {items.map((item) => {
          const isZero = item.value === 0;
          return (
            <div
              key={item.label}
              className="flex items-baseline gap-1.5 px-3 first:pl-0 border-l border-line first:border-l-0"
            >
              <dt className="text-muted">{item.label}</dt>
              <dd
                className={cn(
                  'tabular-nums',
                  isZero ? 'font-normal text-muted' : 'font-semibold text-ink',
                  item.alert && !isZero && 'text-status-danger',
                )}
              >
                {item.value}
              </dd>
            </div>
          );
        })}
      </dl>
      {end && <div className="flex flex-wrap items-center gap-2">{end}</div>}
    </div>
  );
}
