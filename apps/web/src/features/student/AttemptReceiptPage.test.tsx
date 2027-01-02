import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { attemptsApi, type StudentAttemptReceipt } from '@/features/attempts/attempts.api';
import { AttemptReceiptPage } from './AttemptReceiptPage';

vi.mock('@/app/layouts/RoleShell', () => ({ RoleShell: ({ children }: { children: ReactNode }) => <main>{children}</main> }));

async function openReceipt(status: string) {
  const receipt: StudentAttemptReceipt = {
    attemptId: 'att-1',
    sessionId: 's1',
    sessionTitle: 'Ca thi thử',
    status,
    submissionType: status === 'SUBMITTED' ? 'STUDENT' : null,
    startedAt: null,
    submittedAt: null,
    answeredCount: 1,
    totalQuestions: 2,
    scorePublished: false,
    finalScore: null,
    maxScore: null,
    passed: null,
    publishedAt: null,
    details: [],
  };
  vi.spyOn(attemptsApi, 'getReceipt').mockResolvedValue(receipt);
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter initialEntries={['/student/attempts/att-1/receipt']}>
        <Routes>
          <Route path="/student/attempts/:attemptId/receipt" element={<AttemptReceiptPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
  await screen.findByText('Ca thi thử');
}

describe('AttemptReceiptPage', () => {
  afterEach(cleanup);

  it('only says submitted when the server says so', async () => {
    await openReceipt('SUBMITTED');
    expect(screen.getByText('Đã nộp bài')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Tiếp tục làm bài' })).toBeNull();
  });

  it('offers the way back to a reopened attempt', async () => {
    await openReceipt('IN_PROGRESS');
    expect(screen.getByText('Chưa nộp bài')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tiếp tục làm bài' })).toBeInTheDocument();
  });

  it('does not treat a voided attempt as waiting or submitted', async () => {
    await openReceipt('VOIDED');
    expect(screen.getByText('Lượt thi không còn hiệu lực')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Tiếp tục làm bài' })).toBeNull();
  });
});
