import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '@/components/ui';
import { attemptsApi, pendingAnswerQueue, type AttemptWorkspace } from '@/features/attempts/attempts.api';
import type { AppUserError } from '@/lib/error-messages';
import { AttemptWorkspacePage } from './AttemptWorkspacePage';

vi.mock('@/features/control/control.api', () => ({
  createAttemptControlStompClient: () => ({ activate: () => undefined, deactivate: () => Promise.resolve() }),
}));
vi.mock('@/features/proctoring/useExamProctoring', () => ({
  useExamProctoring: () => ({
    videoRef: { current: null },
    cameraState: 'idle',
    cameraTrackLost: false,
    cameraError: null,
    isFullscreen: true,
    requestFullscreenMode: async () => undefined,
    restartCamera: async () => undefined,
  }),
}));

const ATTEMPT = 'att-1';

function workspace(): AttemptWorkspace {
  const now = new Date();
  return {
    attempt: {
      attemptId: ATTEMPT,
      sessionId: 's1',
      sessionCode: 'CA1',
      sessionTitle: 'Ca thi thử',
      attemptNo: 1,
      status: 'IN_PROGRESS',
      requireFaceVerification: false,
      allowBackNavigation: true,
      allowReviewBeforeSubmit: true,
      enableBrowserMonitoring: false,
      requireFullscreen: false,
      enableContinuousAi: false,
      aiCheckIntervalSeconds: 10,
      serverNow: now.toISOString(),
      startedAt: now.toISOString(),
      deadlineAt: new Date(now.getTime() + 3_600_000).toISOString(),
      remainingSeconds: 3600,
      duplicateDeviceDetected: false,
      sessionStartsAt: now.toISOString(),
      reverifyRequestedAt: null,
      reverifyReason: null,
    },
    questions: [
      {
        examVersionQuestionId: 'q1',
        displayOrder: 1,
        content: 'Câu hỏi một',
        questionType: 'SINGLE_CHOICE',
        points: 1,
        markedForReview: false,
        attachments: [],
        options: ['A', 'B', 'C'].map((label, i) => ({ optionId: `o${label}`, label: `Phương án ${label}`, displayOrder: i + 1 })),
      },
    ],
    savedAnswers: {
      q1: { examVersionQuestionId: 'q1', selectedOptionIds: ['oA'], answerVersion: 1, savedAt: now.toISOString() },
    },
  };
}

type SyncResponse = Awaited<ReturnType<typeof attemptsApi.syncPending>>;

function saved(ops: Parameters<typeof attemptsApi.syncPending>[1], version: number): SyncResponse {
  return {
    serverNow: new Date().toISOString(),
    remainingSeconds: 3500,
    attemptStatus: 'IN_PROGRESS',
    results: ops.map((op) => ({
      idempotencyKey: op.idempotencyKey,
      examVersionQuestionId: op.examVersionQuestionId,
      outcome: 'SAVED',
      answerVersion: version,
      savedAt: new Date().toISOString(),
    })),
  };
}

function renderPage() {
  render(
    <ToastProvider>
      <MemoryRouter initialEntries={[`/student/attempts/${ATTEMPT}`]}>
        <Routes>
          <Route path="/student/attempts/:attemptId" element={<AttemptWorkspacePage />} />
          <Route path="/student/attempts/:attemptId/receipt" element={<div>Biên nhận</div>} />
          <Route path="/student/sessions" element={<div>Danh sách ca thi</div>} />
        </Routes>
      </MemoryRouter>
    </ToastProvider>,
  );
}

async function openWorkspace() {
  renderPage();
  await screen.findByRole('radio', { name: /Phương án A/ });
}

const choose = (label: string) => fireEvent.click(screen.getByRole('radio', { name: new RegExp(`Phương án ${label}`) }));

describe('AttemptWorkspacePage: no answer is lost silently', () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    vi.spyOn(attemptsApi, 'reconnect').mockImplementation(async () => workspace());
  });

  it('does not submit while an answer is still unsaved, and lets the student decide', async () => {
    const down: AppUserError = { code: 'INTERNAL_ERROR', message: 'Hệ thống đang bận.', fieldErrors: {} };
    const sync = vi.spyOn(attemptsApi, 'syncPending').mockRejectedValue(down);
    const submit = vi.spyOn(attemptsApi, 'submit').mockResolvedValue({} as Awaited<ReturnType<typeof attemptsApi.submit>>);
    await openWorkspace();
    choose('B');
    await waitFor(() => expect(sync).toHaveBeenCalled());

    fireEvent.click(screen.getByRole('button', { name: 'Nộp bài' }));
    expect(screen.queryByRole('button', { name: 'Vẫn nộp bài' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận nộp bài' }));

    await screen.findByText(/Còn 1 câu chưa lưu được lên máy chủ/);
    expect(submit).not.toHaveBeenCalled();
    expect(pendingAnswerQueue.load(ATTEMPT)).toHaveLength(1);

    sync.mockImplementation(async (_id, ops) => saved(ops, 2));
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
    await screen.findByText('Biên nhận');
    expect(submit).toHaveBeenCalledTimes(1);
  });

  it('waits for a save in flight and also sends the choice made meanwhile before submitting', async () => {
    const order: string[] = [];
    let release: () => void = () => undefined;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    const sync = vi.spyOn(attemptsApi, 'syncPending').mockImplementation(async (_id, ops) => {
      const first = order.length === 0;
      order.push(`sync:${ops.map((op) => `${op.selectedOptionIds.join()}@${op.expectedAnswerVersion ?? '-'}`).join('|')}`);
      if (first) await gate;
      return saved(ops, order.length + 1);
    });
    vi.spyOn(attemptsApi, 'submit').mockImplementation(async () => {
      order.push('submit');
      return {} as Awaited<ReturnType<typeof attemptsApi.submit>>;
    });
    await openWorkspace();
    choose('B');
    await waitFor(() => expect(sync).toHaveBeenCalledTimes(1));
    choose('C');
    fireEvent.click(screen.getByRole('button', { name: 'Nộp bài' }));
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận nộp bài' }));
    expect(order).toEqual(['sync:oB@1']);

    release();
    await screen.findByText('Biên nhận');
    expect(order).toEqual(['sync:oB@1', 'sync:oC@-', 'submit']);
  });

  it('shows the frozen time while the attempt is paused, not the time left to the old deadline', async () => {
    vi.spyOn(attemptsApi, 'reconnect').mockImplementation(async () => {
      const ws = workspace();
      const deadline = new Date(Date.now() + 10 * 60_000).toISOString();
      return { ...ws, attempt: { ...ws.attempt, status: 'PAUSED', deadlineAt: deadline, remainingSeconds: 20 * 60 } };
    });
    await openWorkspace();
    expect(screen.getByText('20:00')).toBeInTheDocument();
  });

  it('leaves the page when the attempt was replaced by a new one', async () => {
    vi.spyOn(attemptsApi, 'reconnect').mockImplementation(async () => {
      const ws = workspace();
      return { ...ws, attempt: { ...ws.attempt, status: 'RESET' } };
    });
    renderPage();
    await screen.findByText('Danh sách ca thi');
  });

  it('leaves the page when the attempt has been voided', async () => {
    const voided: AppUserError = { code: 'ATTEMPT_VOIDED', message: 'Lượt thi đã bị hủy.', fieldErrors: {} };
    vi.spyOn(attemptsApi, 'reconnect').mockRejectedValue(voided);
    renderPage();
    await screen.findByText('Danh sách ca thi');
  });
});
