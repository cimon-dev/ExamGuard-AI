import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AppUserError } from '@/lib/error-messages';
import { faceApi, type VerificationDecision, type VerifyFaceResponse } from './face.api';
import { ReverifyDialog } from './ReverifyDialog';

const FRAMES = ['f1', 'f2', 'f3', 'f4', 'f5', 'f6'];

const camera = vi.hoisted(() => ({
  videoRef: { current: null },
  state: 'ready',
  errorMessage: null,
  startCamera: async () => true,
  stopCamera: () => undefined,
  captureFrame: () => 'f1',
  captureBurst: async () => ['f1', 'f2', 'f3', 'f4', 'f5', 'f6'],
}));
vi.mock('./useWebcam', () => ({ useWebcam: () => camera }));

function verifyResponse(decision: VerificationDecision, remainingRetries = 0): VerifyFaceResponse {
  return {
    verificationLogId: 'log-1',
    attemptId: 'att-1',
    attemptStatus: 'IN_PROGRESS',
    decision,
    reasonCode: decision === 'VERIFIED' ? null : 'FACE_NOT_MATCHED',
    livenessPassed: true,
    livenessScore: 0.9,
    similarityScore: 0.2,
    thresholdUsed: 0.45,
    remainingRetries,
    fallbackToManualReview: false,
    latencyMs: 100,
    quality: null,
  };
}

function renderDialog() {
  const onSettled = vi.fn();
  const onClose = vi.fn();
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ReverifyDialog attemptId="att-1" reason="Nghi có người ngồi thay" onSettled={onSettled} onClose={onClose} />
    </QueryClientProvider>,
  );
  return { onSettled, onClose };
}

async function startCheck() {
  const button = screen.getByRole('button', { name: 'Bắt đầu xác thực' });
  await waitFor(() => expect(button).toBeEnabled());
  fireEvent.click(button);
}

describe('ReverifyDialog', () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.restoreAllMocks();
    camera.state = 'ready';
    vi.spyOn(faceApi, 'createChallenge').mockResolvedValue({
      challengeId: 'ch-1',
      attemptId: 'att-1',
      nonce: 'nonce-1',
      challengeType: 'BLINK',
      instruction: 'Chớp mắt hai lần',
      expiresAt: '2030-01-01T00:00:00Z',
      requiredFrames: 6,
    });
  });

  it('sends real camera frames and only settles when the server confirms the match', async () => {
    const verifyFace = vi.spyOn(faceApi, 'verifyFace').mockResolvedValue(verifyResponse('VERIFIED'));
    const { onSettled } = renderDialog();

    expect(await screen.findByText('Chớp mắt hai lần')).toBeInTheDocument();
    expect(onSettled).not.toHaveBeenCalled();
    await startCheck();

    expect(await screen.findByText('Xác thực thành công. Bạn có thể tiếp tục làm bài.')).toBeInTheDocument();
    expect(verifyFace).toHaveBeenCalledWith({ challengeId: 'ch-1', nonce: 'nonce-1', attemptId: 'att-1', framesBase64: FRAMES });
    expect(onSettled).toHaveBeenCalledTimes(1);
  });

  it('keeps the request open after a mismatch and loads a new challenge', async () => {
    vi.spyOn(faceApi, 'verifyFace').mockResolvedValue(verifyResponse('NOT_VERIFIED', 2));
    const { onSettled } = renderDialog();
    await startCheck();

    expect(await screen.findByText(/Còn 2 lần thử/)).toBeInTheDocument();
    await waitFor(() => expect(faceApi.createChallenge).toHaveBeenCalledTimes(2));
    expect(onSettled).not.toHaveBeenCalled();
  });

  it('tells the student to carry on when the check is handed to the proctor', async () => {
    vi.spyOn(faceApi, 'verifyFace').mockResolvedValue(verifyResponse('MANUAL_REVIEW'));
    const { onSettled, onClose } = renderDialog();
    await startCheck();

    expect(await screen.findByText(/Giám thị đã được báo để kiểm tra trực tiếp/)).toBeInTheDocument();
    expect(onSettled).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục làm bài' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('settles without retrying when the student has no reference face', async () => {
    const noProfile: AppUserError = { code: 'FACE_PROFILE_REQUIRED', message: 'Chưa đăng ký', fieldErrors: {} };
    vi.mocked(faceApi.createChallenge).mockRejectedValue(noProfile);
    const { onSettled } = renderDialog();

    expect(await screen.findByText(/Bạn chưa có khuôn mặt mẫu/)).toBeInTheDocument();
    expect(onSettled).toHaveBeenCalled();
    expect(faceApi.createChallenge).toHaveBeenCalledTimes(1);
  });

  it('hands over a student without a camera and a reference face', async () => {
    camera.state = 'error';
    const noProfile: AppUserError = { code: 'FACE_PROFILE_REQUIRED', message: 'Chưa đăng ký', fieldErrors: {} };
    vi.mocked(faceApi.createChallenge).mockRejectedValue(noProfile);
    const { onSettled } = renderDialog();

    expect(await screen.findByText(/Bạn chưa có khuôn mặt mẫu/)).toBeInTheDocument();
    expect(onSettled).toHaveBeenCalled();
  });

  it('tells a student without a camera what to do and lets the exam go on', async () => {
    camera.state = 'error';
    const { onClose } = renderDialog();

    expect(screen.getByText(/Nếu máy không có camera/)).toBeInTheDocument();
    await waitFor(() => expect(faceApi.createChallenge).toHaveBeenCalled());
    expect(screen.queryByText('Chớp mắt hai lần')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Để sau' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
