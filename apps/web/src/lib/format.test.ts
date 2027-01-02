import { describe, expect, it } from 'vitest';
import { formatDate, formatDateTime, formatRange, formatTime } from './format';

describe('format', () => {
  const start = new Date(2026, 11, 30, 16, 5, 7);

  it('formats times and dates in Vietnamese order with leading zeros', () => {
    expect(formatTime(start)).toBe('16:05');
    expect(formatTime(start, true)).toBe('16:05:07');
    expect(formatDate(start)).toBe('30/12/2026');
    expect(formatDateTime(start)).toBe('16:05 30/12/2026');
  });

  it('keeps date-only values on their own day in every time zone', () => {
    expect(formatDate('2026-09-01')).toBe('01/09/2026');
  });

  it('shows a dash for missing or broken values instead of "Invalid Date"', () => {
    expect(formatDateTime(null)).toBe('—');
    expect(formatDate(undefined)).toBe('—');
    expect(formatDateTime('không phải ngày')).toBe('—');
  });

  it('shortens a range that stays within one day', () => {
    expect(formatRange(start, new Date(2026, 11, 30, 18, 0))).toEqual({
      primary: '16:05 – 18:00',
      secondary: '30/12/2026',
    });
    expect(formatRange(start, new Date(2026, 11, 31, 1, 0))).toEqual({
      primary: '16:05 30/12/2026 –',
      secondary: '01:00 31/12/2026',
    });
  });
});
