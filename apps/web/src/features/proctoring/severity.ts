import type { StatusTone } from '@/components/ui';
import type { SeverityLevel } from './proctoring.api';

/** Mức độ của sự kiện và cảnh báo giám sát, dùng chung cho trang giám sát và trang điều hành. */
export const SIGNAL_SEVERITY_META: Record<SeverityLevel, { label: string; tone: StatusTone }> = {
  INFO: { label: 'Thông tin', tone: 'neutral' },
  LOW: { label: 'Thấp', tone: 'info' },
  MEDIUM: { label: 'Trung bình', tone: 'warning' },
  HIGH: { label: 'Cao', tone: 'danger' },
  CRITICAL: { label: 'Rất cao', tone: 'danger' },
};
