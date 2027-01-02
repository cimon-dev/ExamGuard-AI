import { cleanup, render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '@/components/ui';
import { sessionsApi, type StudentSessionCardItem } from '@/features/sessions/sessions.api';
import { StudentSessionsPage } from './StudentSessionsPage';

const submitted: StudentSessionCardItem = {
  sessionId: 's1',
  code: 'CA-01',
  title: 'Kiểm tra giữa kỳ',
  examTitle: 'Công nghệ phần mềm',
  checkinOpenAt: '2026-01-01T01:00:00Z',
  startsAt: '2026-01-01T01:30:00Z',
  endsAt: '2099-01-01T03:30:00Z',
  durationMinutes: 60,
  sessionStatus: 'LIVE',
  accessStatus: 'ALLOWED',
  assignedVariantCode: 'M01',
  requireFaceVerification: false,
  requireLiveness: false,
  latestAttemptId: 'a1',
  latestAttemptStatus: 'SUBMITTED',
  latestSubmittedAt: '2026-01-01T02:30:00Z',
  latestSubmittedAttemptId: 'a1',
  attemptAvailable: false,
};

async function show(item: Partial<StudentSessionCardItem>) {
  vi.spyOn(sessionsApi, 'listMyStudentSessions').mockResolvedValue([{ ...submitted, ...item }]);
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ToastProvider>
        <MemoryRouter>
          <StudentSessionsPage />
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  );
  await screen.findByText('CA-01');
}

const button = (name: string) => screen.queryByRole('button', { name });

describe('StudentSessionsPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('offers only the receipt once every attempt is used', async () => {
    await show({});
    expect(screen.getByText('Đã nộp bài')).toBeTruthy();
    expect(button('Biên nhận')).toBeTruthy();
    expect(button('Vào thi')).toBeNull();
  });

  it('lets a student with a granted retake enter again and keeps the receipt', async () => {
    await show({ accessStatus: 'RETAKE_GRANTED', attemptAvailable: true });
    expect(screen.getByText('Được thi lại')).toBeTruthy();
    expect(button('Vào thi')).toBeTruthy();
    expect(button('Biên nhận')).toBeTruthy();
  });

  it('does not offer an entry that the server would refuse', async () => {
    await show({ latestAttemptStatus: 'VOIDED', latestSubmittedAttemptId: null });
    expect(screen.getByText('Liên hệ giám thị')).toBeTruthy();
    expect(button('Vào thi')).toBeNull();
    cleanup();
    await show({ latestAttemptId: null, latestAttemptStatus: null, latestSubmittedAttemptId: null, endsAt: '2026-01-01T03:30:00Z' });
    expect(screen.getByText('Đã hết giờ')).toBeTruthy();
    expect(button('Vào thi')).toBeNull();
  });

  it('keeps the receipt of the earlier attempt after the retake was opened', async () => {
    await show({ latestAttemptId: 'a2', latestAttemptStatus: 'READY', attemptAvailable: true });
    expect(button('Vào thi')).toBeTruthy();
    expect(button('Biên nhận')).toBeTruthy();
    cleanup();
    await show({ latestAttemptId: 'a2', latestAttemptStatus: 'EXPIRED', sessionStatus: 'CLOSED' });
    expect(button('Vào thi')).toBeNull();
    expect(button('Biên nhận')).toBeTruthy();
  });
});
