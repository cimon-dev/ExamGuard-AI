import type { ReactNode } from 'react';
import { AlertCircle, Loader2, Lock, WifiOff } from 'lucide-react';
import { cn } from '@/lib/cn';
import { Button } from './Button';

interface StateFrameProps {
  /** Bỏ khung khi khối nằm sẵn trong bảng hoặc bảng trượt. */
  bare?: boolean;
}

const frame = (bare: boolean | undefined) => (bare ? '' : 'border border-line bg-page');

export function LoadingState({ message = 'Đang tải dữ liệu...', bare }: { message?: string } & StateFrameProps) {
  return (
    <div
      role="status"
      className={cn('py-10 px-4 flex items-center justify-center gap-2 text-[13px] text-muted', frame(bare))}
    >
      <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
      <span>{message}</span>
    </div>
  );
}

export function EmptyState({
  message = 'Chưa có dữ liệu.',
  action,
  bare,
}: { message?: string; action?: ReactNode } & StateFrameProps) {
  return (
    <div className={cn('py-10 px-4 flex flex-col items-center justify-center gap-3 text-center', frame(bare))}>
      <p className="text-[14px] text-muted">{message}</p>
      {action}
    </div>
  );
}

export function ErrorState({
  message = 'Không tải được dữ liệu. Vui lòng thử lại.',
  onRetry,
  bare,
}: { message?: string; onRetry?: () => void } & StateFrameProps) {
  return (
    <div
      role="alert"
      className={cn('py-10 px-4 flex flex-col items-center justify-center gap-3 text-center', frame(bare))}
    >
      <AlertCircle className="h-5 w-5 text-status-danger" aria-hidden="true" />
      <p className="text-[14px] text-ink">{message}</p>
      {onRetry && (
        <Button variant="secondary" size="sm" onClick={onRetry}>
          Thử lại
        </Button>
      )}
    </div>
  );
}

export function PermissionDeniedState({
  message = 'Bạn không có quyền truy cập mục này.',
  onBack,
}: {
  message?: string;
  onBack?: () => void;
}) {
  return (
    <div
      role="alert"
      className="py-10 px-4 border border-line bg-page flex flex-col items-center justify-center gap-3 text-center"
    >
      <Lock className="h-5 w-5 text-muted" aria-hidden="true" />
      <p className="text-[14px] text-ink">{message}</p>
      {onBack && (
        <Button variant="secondary" size="sm" onClick={onBack}>
          Quay lại
        </Button>
      )}
    </div>
  );
}

export function OfflineBanner({
  message = 'Mất kết nối mạng. Thao tác chưa đồng bộ sẽ được gửi lại khi có mạng.',
}: {
  message?: string;
}) {
  return (
    <div
      role="alert"
      className="w-full border-b border-line bg-subtle px-4 lg:px-5 py-2 flex items-center gap-2 text-[13px] text-ink"
    >
      <WifiOff className="h-4 w-4 shrink-0 text-status-warning" aria-hidden="true" />
      <span>{message}</span>
    </div>
  );
}
