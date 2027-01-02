import type { ReactNode } from 'react';
import { Clock } from 'lucide-react';
import { cn } from '@/lib/cn';
import { OfflineBanner, StatusTag } from '@/components/ui';

export type SaveSyncState = 'saved' | 'pending' | 'offline';

export interface ExamShellProps {
  examTitle: string;
  formattedTimeRemaining: string;
  isTimeCritical?: boolean;
  saveState: SaveSyncState;
  savedAtLabel?: string;
  submitAction?: ReactNode;
  children: ReactNode;
}

export function ExamShell({
  examTitle,
  formattedTimeRemaining,
  isTimeCritical = false,
  saveState,
  savedAtLabel,
  submitAction,
  children,
}: ExamShellProps) {
  const saveTag =
    saveState === 'saved'
      ? {
          label: savedAtLabel ? (
            <>
              Đã lưu<span className="hidden sm:inline"> lúc {savedAtLabel}</span>
            </>
          ) : (
            'Đã lưu'
          ),
          tone: 'success' as const,
        }
      : saveState === 'pending'
        ? { label: 'Chờ đồng bộ', tone: 'warning' as const }
        : { label: 'Mất kết nối', tone: 'danger' as const };

  return (
    <div className="min-h-screen bg-page text-ink flex flex-col">
      <div className="sticky top-0 z-30">
        <header className="h-[48px] px-4 sm:px-5 border-b border-line bg-page flex items-center justify-between gap-3 sm:gap-5">
          <div className="min-w-0 flex items-center">
            <span className="text-[14px] font-semibold text-ink truncate">{examTitle}</span>
          </div>

          <div className="flex items-center gap-3 sm:gap-5 shrink-0">
            <StatusTag label={saveTag.label} tone={saveTag.tone} className="tabular-nums" />

            <div
              role="timer"
              aria-label="Thời gian còn lại"
              className={cn(
                'inline-flex items-center gap-2 px-2.5 h-[32px] border border-line bg-page text-[16px] font-semibold tabular-nums',
                isTimeCritical ? 'text-status-danger border-status-danger' : 'text-ink',
              )}
            >
              <Clock className="h-4 w-4 shrink-0" aria-hidden="true" />
              <span>{formattedTimeRemaining}</span>
            </div>

            {submitAction}
          </div>
        </header>

        {saveState === 'offline' && (
          <OfflineBanner message="Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng." />
        )}
      </div>

      <main className="flex-1 p-4 sm:p-5 min-w-0">{children}</main>
    </div>
  );
}
