import type { ReactNode } from 'react';
import { Loader2, Lock, WifiOff } from 'lucide-react';
import { Button } from './Button';

export function LoadingState({ message = 'Đang tải dữ liệu...' }: { message?: string }) {
  return (
    <div className="py-10 px-4 border border-line bg-page flex items-center justify-center gap-2 text-[13px] text-muted">
      <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
      <span>{message}</span>
    </div>
  );
}

export function EmptyState({ message = 'Chưa có dữ liệu.', action }: { message?: string; action?: ReactNode }) {
  return (
    <div className="py-10 px-4 border border-line bg-page flex flex-col items-center justify-center gap-3 text-center">
      <p className="text-[14px] text-muted">{message}</p>
      {action}
    </div>
  );
}

export function ErrorState({
  message = 'Không tải được dữ liệu. Vui lòng thử lại.',
  onRetry,
}: {
  message?: string;
  onRetry?: () => void;
}) {
  return (
    <div role="alert" className="py-8 px-4 border border-line border-l-2 border-l-status-danger bg-subtle flex flex-col items-center justify-center gap-3 text-center">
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
    <div role="alert" className="py-10 px-4 border border-line bg-page flex flex-col items-center justify-center gap-3 text-center">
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
      className="w-full border-b border-line bg-subtle px-4 py-2 flex items-center gap-2 text-[13px] text-status-warning font-medium"
    >
      <WifiOff className="h-4 w-4 shrink-0" aria-hidden="true" />
      <span>{message}</span>
    </div>
  );
}

