type DateInput = string | number | Date | null | undefined;

const EMPTY = '—';

function parse(value: DateInput): Date | null {
  if (value === null || value === undefined || value === '') return null;
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

const pad = (value: number) => String(value).padStart(2, '0');

/** "16:51", hoặc "16:51:07" khi cần giây. */
export function formatTime(value: DateInput, withSeconds = false): string {
  const date = parse(value);
  if (!date) return EMPTY;
  const base = `${pad(date.getHours())}:${pad(date.getMinutes())}`;
  return withSeconds ? `${base}:${pad(date.getSeconds())}` : base;
}

/**
 * "30/12/2026". Ngày không kèm giờ ("2026-09-01") được đọc nguyên văn để không lệch một ngày theo múi giờ.
 */
export function formatDate(value: DateInput): string {
  if (typeof value === 'string') {
    const dateOnly = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
    if (dateOnly) return `${dateOnly[3]}/${dateOnly[2]}/${dateOnly[1]}`;
  }
  const date = parse(value);
  return date ? `${pad(date.getDate())}/${pad(date.getMonth() + 1)}/${date.getFullYear()}` : EMPTY;
}

/** "16:51 30/12/2026". */
export function formatDateTime(value: DateInput, withSeconds = false): string {
  return parse(value) ? `${formatTime(value, withSeconds)} ${formatDate(value)}` : EMPTY;
}

/** Tách khoảng thời gian thành hai dòng ngắn: giờ và ngày. Khác ngày thì mỗi dòng là một mốc đầy đủ. */
export function formatRange(start: DateInput, end: DateInput): { primary: string; secondary: string } {
  if (formatDate(start) === formatDate(end)) {
    return { primary: `${formatTime(start)} – ${formatTime(end)}`, secondary: formatDate(start) };
  }
  return { primary: `${formatDateTime(start)} –`, secondary: formatDateTime(end) };
}
