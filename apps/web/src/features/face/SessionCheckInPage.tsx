import { useCallback, useEffect, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { ArrowLeft, Camera, CheckCircle2, Play, RefreshCw, ShieldCheck } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  Button,
  Checkbox,
  ErrorState,
  InlineAlert,
  LoadingState,
  StatusTag,
  useToast,
} from '@/components/ui';
import { attemptsApi, type AttemptState } from '@/features/attempts/attempts.api';
import { cn } from '@/lib/cn';
import { extractUserError, getUserErrorMessage } from '@/lib/error-messages';
import { formatTime } from '@/lib/format';
import { faceApi } from './face.api';
import { useFaceVerification } from './useFaceVerification';
import { useWebcam } from './useWebcam';

type CheckInStep = 1 | 2 | 3;

/** Longer delays overflow the browser timer and would fire at once. */
const MAX_TIMEOUT_MS = 2_147_483_647;

export function SessionCheckInPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
  const navigate = useNavigate();
  const { notify } = useToast();

  const webcam = useWebcam();
  const { videoRef, state: cameraState, errorMessage: cameraError, startCamera, stopCamera } = webcam;

  const [step, setStep] = useState<CheckInStep>(1);
  const [rulesAccepted, setRulesAccepted] = useState(false);

  const [attempt, setAttempt] = useState<AttemptState | null>(null);
  const [initLoading, setInitLoading] = useState(true);
  const [initError, setInitError] = useState<string | null>(null);

  const [startsInMs, setStartsInMs] = useState(0);

  const {
    challenge,
    challengeError,
    challengeLoading,
    requestChallenge,
    verify,
    verifying,
    verifyError,
    result: verifyResult,
    progress: capturingProgress,
  } = useFaceVerification(webcam, (res) => {
    setAttempt((prev) => (prev ? { ...prev, status: res.attemptStatus } : prev));
    if (res.decision === 'VERIFIED') {
      notify('Xác thực khuôn mặt thành công.', 'success');
    }
  });

  const profileQuery = useQuery({
    queryKey: ['face-profile-me'],
    queryFn: () => faceApi.getMyProfile(),
  });

  const loadAttemptState = useCallback(async () => {
    if (!sessionId) return;
    setInitLoading(true);
    setInitError(null);
    try {
      const state = await attemptsApi.enterSession(sessionId);
      setAttempt(state);
      setStartsInMs(Math.max(0, Date.parse(state.sessionStartsAt) - Date.parse(state.serverNow)));
      if (state.status === 'IN_PROGRESS' || state.status === 'INTERRUPTED' || state.status === 'RECONNECTING') {
        navigate(`/student/attempts/${state.attemptId}`, { replace: true });
        return;
      }
      if (state.status === 'SUBMITTED' || state.status === 'AUTO_SUBMITTED') {
        navigate(`/student/attempts/${state.attemptId}/receipt`, { replace: true });
        return;
      }
    } catch (err) {
      setInitError(extractUserError(err).message);
    } finally {
      setInitLoading(false);
    }
  }, [sessionId, navigate]);

  useEffect(() => {
    void loadAttemptState();
  }, [loadAttemptState]);

  // The start button opens by itself once the server-side start time is reached
  useEffect(() => {
    if (startsInMs <= 0 || startsInMs > MAX_TIMEOUT_MS) return;
    const id = window.setTimeout(() => setStartsInMs(0), startsInMs);
    return () => window.clearTimeout(id);
  }, [startsInMs]);

  // Automatically request a challenge when entering Step 3 in AUTHENTICATING state
  useEffect(() => {
    if (
      step === 3 &&
      attempt &&
      attempt.requireFaceVerification &&
      attempt.status === 'AUTHENTICATING' &&
      profileQuery.data?.enrolled &&
      !challenge &&
      !challengeLoading &&
      !challengeError &&
      !verifying
    ) {
      requestChallenge(attempt.attemptId);
    }
  }, [step, attempt, profileQuery.data?.enrolled, challenge, challengeLoading, challengeError, requestChallenge, verifying]);

  // Once cleared, step 3 no longer shows the camera, so it must not keep recording either
  const cameraDone = step === 3 && attempt !== null && (!attempt.requireFaceVerification || attempt.status === 'READY');
  useEffect(() => {
    if (cameraDone) stopCamera();
  }, [cameraDone, stopCamera]);

  const startExamMutation = useMutation({
    mutationFn: async () => {
      if (!attempt) throw new Error('Không tìm thấy lượt thi.');
      if (attempt.status === 'AUTHENTICATING' && !attempt.requireFaceVerification) {
        await attemptsApi.verifyReady(attempt.attemptId);
      }
      await attemptsApi.start(attempt.attemptId);
      return attempt.attemptId;
    },
    onSuccess: (attemptId) => {
      stopCamera();
      navigate(`/student/attempts/${attemptId}`, { replace: true });
    },
    onError: (err) => {
      notify(extractUserError(err).message, 'danger');
    },
  });

  const refreshStatus = async () => {
    if (!sessionId) return;
    try {
      const latest = await attemptsApi.enterSession(sessionId);
      setAttempt(latest);
      if (latest.status === 'READY') {
        notify('Giám thị đã xác nhận. Bạn có thể bắt đầu làm bài.', 'success');
      }
    } catch (err) {
      notify(extractUserError(err).message, 'danger');
    }
  };

  if (initLoading) {
    return (
      <div className="min-h-screen bg-page flex items-center justify-center">
        <LoadingState message="Đang khởi tạo phiên check-in..." />
      </div>
    );
  }

  if (initError || !attempt) {
    return (
      <div className="min-h-screen bg-page p-6">
        <ErrorState
          message={initError ?? 'Không thể mở phiên check-in.'}
          onRetry={() => void loadAttemptState()}
        />
      </div>
    );
  }

  const isOnline = typeof navigator === 'undefined' ? true : navigator.onLine;
  const faceRequired = attempt.requireFaceVerification;
  const alreadyCleared = !faceRequired || attempt.status === 'READY';
  const profileEnrolled = Boolean(profileQuery.data?.enrolled);
  const canProceedStep2 = isOnline && (alreadyCleared || (cameraState === 'ready' && profileEnrolled));
  const missing = [
    !isOnline && 'kết nối mạng',
    !alreadyCleared && cameraState !== 'ready' && 'camera',
    !alreadyCleared && !profileQuery.isLoading && !profileEnrolled && 'khuôn mặt mẫu',
  ].filter(Boolean);
  const awaitingReview =
    attempt.status === 'REQUIRES_REVIEW' ||
    verifyResult?.decision === 'MANUAL_REVIEW' ||
    verifyResult?.decision === 'SERVICE_UNAVAILABLE';

  const steps: { id: CheckInStep; label: string }[] = [
    { id: 1, label: '1. Quy chế & Đồng ý' },
    { id: 2, label: '2. Kiểm tra thiết bị' },
    { id: 3, label: '3. Xác thực khuôn mặt' },
  ];

  return (
    <div className="min-h-screen bg-page text-ink flex flex-col">
      {/* Minimal 48px Top Header (No Admin Sidebar) */}
      <header className="h-12 border-b border-line bg-page px-4 sm:px-5 flex items-center justify-between gap-3 shrink-0">
        <div className="flex items-center gap-3 min-w-0">
          <span className="text-[14px] font-semibold tracking-tight text-ink">ExamGuard AI</span>
          <span className="text-line">|</span>
          <span className="truncate text-[13px] text-muted">
            {attempt.sessionCode} — {attempt.sessionTitle}
          </span>
        </div>
        <Button
          variant="ghost"
          size="sm"
          onClick={() => {
            stopCamera();
            navigate('/student/sessions');
          }}
        >
          <ArrowLeft className="h-4 w-4" aria-hidden="true" />
          <span>Danh sách ca thi</span>
        </Button>
      </header>

      <main className="mx-auto w-full max-w-4xl px-4 sm:px-5 py-6 space-y-5 flex-1">
        {/* Flat 3-Step Bar */}
        <nav aria-label="Tiến trình check-in" className="grid grid-cols-3 border border-line bg-page">
          {steps.map((s, idx) => {
            const active = step === s.id;
            const done = step > s.id;
            return (
              <div
                key={s.id}
                aria-current={active ? 'step' : undefined}
                className={cn(
                  'px-3 sm:px-4 py-2.5 text-[13px] font-medium flex items-center justify-between gap-2 border-b-2',
                  idx > 0 && 'border-l border-l-line',
                  active ? 'bg-subtle text-primary border-b-primary' : 'border-b-transparent',
                  !active && (done ? 'text-ink' : 'text-muted'),
                )}
              >
                <span>{s.label}</span>
                {done ? <CheckCircle2 className="h-4 w-4 shrink-0 text-status-success" aria-hidden="true" /> : null}
              </div>
            );
          })}
        </nav>

        {/* STEP 1: Quy chế & Đồng ý */}
        {step === 1 ? (
          <section className="border border-line bg-page p-5 space-y-4">
            <h1 className="text-[16px] font-semibold text-ink">Quy chế phòng thi & Quyền riêng tư</h1>
            <div className="max-h-52 overflow-y-auto border border-line bg-subtle p-4 text-[13px] text-ink space-y-2">
              <p>1. Đồng hồ làm bài được tính trực tiếp từ máy chủ ngay khi bạn bấm Bắt đầu làm bài.</p>
              <p>2. Đáp án được tự động lưu. Nếu mạng gián đoạn, bài làm sẽ được giữ tạm và tự đồng bộ lại.</p>
              <p>3. Không nhờ người khác làm thay, không rời khỏi màn hình thi hoặc sử dụng tài liệu trái phép.</p>
              {faceRequired ? (
                <p>
                  4. Ca thi áp dụng xác thực khuôn mặt và kiểm tra người thật trước khi vào thi. Ảnh chỉ xử lý tạm trong bộ nhớ và không lưu ảnh thô dài hạn.
                </p>
              ) : null}
            </div>

            <Checkbox
              checked={rulesAccepted}
              onChange={(e) => setRulesAccepted(e.target.checked)}
              label="Tôi đã đọc và đồng ý tuân thủ quy chế phòng thi cũng như chính sách xử lý dữ liệu xác thực."
            />

            <div className="flex justify-end border-t border-line pt-4">
              <Button variant="primary" disabled={!rulesAccepted} onClick={() => setStep(2)}>
                Tiếp tục
              </Button>
            </div>
          </section>
        ) : null}

        {/* STEP 2 & 3 Shared Camera Mount so stream stays live seamlessly */}
        {step >= 2 ? (
          <section className="border border-line bg-page p-5 space-y-4">
            <div className="grid grid-cols-1 gap-5 md:grid-cols-12">
              {/* Camera Viewport */}
              {cameraDone ? null : (
                <div className="md:col-span-6 space-y-3">
                  {step === 3 && !awaitingReview ? (
                    <p role="status" className="min-h-[28px] text-[18px] leading-7 font-semibold text-ink">
                      {challenge ? (
                        challenge.instruction
                      ) : challengeLoading ? (
                        <span className="text-[13px] font-normal text-muted">Đang tạo thử thách xác thực...</span>
                      ) : null}
                    </p>
                  ) : null}

                  <div className="relative aspect-[4/3] w-full border border-line bg-subtle overflow-hidden flex items-center justify-center">
                    <video
                      ref={videoRef}
                      playsInline
                      muted
                      className={`h-full w-full object-cover ${cameraState === 'ready' ? 'block' : 'hidden'}`}
                    />
                    {cameraState !== 'ready' ? (
                      <div className="flex flex-col items-center gap-2 text-[13px] text-muted px-4 text-center">
                        <Camera className="h-6 w-6 text-muted" aria-hidden="true" />
                        <span>{cameraState === 'starting' ? 'Đang khởi động camera...' : 'Camera chưa bật'}</span>
                      </div>
                    ) : null}
                  </div>

                  {cameraError ? <InlineAlert tone="danger" message={cameraError} /> : null}

                  {cameraState !== 'ready' ? (
                    <Button variant="secondary" size="sm" onClick={() => void startCamera()} loading={cameraState === 'starting'}>
                      <Camera className="h-4 w-4" aria-hidden="true" />
                      <span>Kiểm tra camera</span>
                    </Button>
                  ) : null}
                </div>
              )}

              {/* Right Column: Step 2 Checklist OR Step 3 Verification */}
              <div className={cn('flex flex-col justify-between gap-4', cameraDone ? 'md:col-span-12' : 'md:col-span-6')}>
                {step === 2 ? (
                  <>
                    <div className="space-y-3">
                      <h2 className="text-[16px] font-semibold text-ink">Kiểm tra thiết bị & Hồ sơ</h2>
                      <div className="border border-line divide-y divide-line text-[13px]">
                        <div className="flex items-center justify-between px-3 py-2.5">
                          <span>Kết nối mạng</span>
                          <StatusTag tone={isOnline ? 'success' : 'danger'} label={isOnline ? 'Ổn định' : 'Mất mạng'} />
                        </div>
                        <div className="flex items-center justify-between px-3 py-2.5">
                          <span>Camera</span>
                          <StatusTag
                            tone={cameraState === 'ready' ? 'success' : 'warning'}
                            label={cameraState === 'ready' ? 'Sẵn sàng' : 'Chưa kiểm tra'}
                          />
                        </div>
                        {faceRequired ? (
                          <div className="flex items-center justify-between px-3 py-2.5">
                            <span>Khuôn mặt mẫu</span>
                            {attempt.status === 'READY' ? (
                              <StatusTag tone="success" label="Đã phê duyệt" />
                            ) : profileQuery.isLoading ? (
                              <span className="text-muted">Đang kiểm tra...</span>
                            ) : profileEnrolled ? (
                              <StatusTag tone="success" label="Đã đăng ký" />
                            ) : (
                              <StatusTag tone="warning" label="Chưa đăng ký" />
                            )}
                          </div>
                        ) : null}
                      </div>

                      {faceRequired && attempt.status !== 'READY' && !profileQuery.isLoading && !profileEnrolled ? (
                        <InlineAlert
                          tone="warning"
                          message="Bạn chưa đăng ký khuôn mặt mẫu. Vui lòng đăng ký trước khi xác thực vào thi."
                          action={
                            <Button
                              variant="primary"
                              size="sm"
                              onClick={() => {
                                stopCamera();
                                navigate(`/student/face-profile?returnTo=/student/sessions/${sessionId}/check-in`);
                              }}
                            >
                              Đăng ký ngay
                            </Button>
                          }
                        />
                      ) : null}
                    </div>

                    <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4 lg:flex-nowrap">
                      <Button
                        variant="secondary"
                        onClick={() => {
                          // The rules step shows no preview, so the camera must not keep running behind it.
                          stopCamera();
                          setStep(1);
                        }}
                      >
                        Quay lại
                      </Button>
                      {missing.length > 0 ? (
                        <span className="order-first w-full text-right text-[12px] leading-4 text-muted lg:order-none">
                          Còn thiếu: {missing.join(', ')}
                        </span>
                      ) : null}
                      <Button variant="primary" disabled={!canProceedStep2} onClick={() => setStep(3)}>
                        Tiếp tục xác thực
                      </Button>
                    </div>
                  </>
                ) : (
                  /* STEP 3: Face + Active Liveness Verification */
                  <>
                    <div className="space-y-3">
                      <div className="flex items-center justify-between">
                        <h2 className="text-[16px] font-semibold text-ink">Xác thực khuôn mặt</h2>
                        <StatusTag
                          tone={
                            attempt.status === 'READY'
                              ? 'success'
                              : attempt.status === 'REQUIRES_REVIEW'
                                ? 'warning'
                                : verifying
                                  ? 'info'
                                  : 'neutral'
                          }
                          label={
                            attempt.status === 'READY'
                              ? 'Đã xác thực'
                              : attempt.status === 'REQUIRES_REVIEW'
                                ? 'Chờ giám thị'
                                : verifying
                                  ? 'Đang xác thực'
                                  : 'Chưa xác thực'
                          }
                        />
                      </div>

                      {alreadyCleared ? (
                        <InlineAlert
                          tone="success"
                          message="Bạn đã hoàn tất check-in và đủ điều kiện vào phòng thi."
                        />
                      ) : awaitingReview ? (
                        <div className="space-y-3">
                          <InlineAlert
                            tone="warning"
                            message={
                              verifyResult?.decision === 'SERVICE_UNAVAILABLE'
                                ? getUserErrorMessage('AI_SERVICE_UNAVAILABLE')
                                : 'Yêu cầu xác thực đã được chuyển cho giám thị phòng thi. Vui lòng giữ nguyên trang và chờ xác nhận.'
                            }
                          />
                          <Button variant="secondary" size="sm" onClick={() => void refreshStatus()}>
                            <RefreshCw className="h-4 w-4" aria-hidden="true" />
                            <span>Kiểm tra trạng thái phê duyệt</span>
                          </Button>
                        </div>
                      ) : (
                        <div className="space-y-3">
                          {challengeError ? <InlineAlert tone="danger" message={challengeError.message} /> : null}
                          {verifyError ? <InlineAlert tone="warning" message={verifyError.message} /> : null}

                          {verifyResult &&
                          (verifyResult.decision === 'RETRY_REQUIRED' || verifyResult.decision === 'NOT_VERIFIED') ? (
                            <InlineAlert
                              tone="warning"
                              message={`${getUserErrorMessage(verifyResult.reasonCode)} (Còn ${verifyResult.remainingRetries} lần thử)`}
                            />
                          ) : null}

                          {capturingProgress ? (
                            <div className="text-[13px] font-medium text-primary">{capturingProgress}</div>
                          ) : null}

                          <div className="flex flex-wrap items-center gap-2 pt-1">
                            {challenge ? (
                              <Button
                                variant="primary"
                                loading={verifying}
                                onClick={verify}
                              >
                                <ShieldCheck className="h-4 w-4" aria-hidden="true" />
                                <span>Bắt đầu xác thực</span>
                              </Button>
                            ) : (
                              <Button
                                variant="primary"
                                loading={challengeLoading}
                                onClick={() => requestChallenge(attempt.attemptId)}
                              >
                                <RefreshCw className="h-4 w-4" aria-hidden="true" />
                                <span>Tải thử thách mới</span>
                              </Button>
                            )}
                          </div>
                        </div>
                      )}
                    </div>

                    <div className="flex items-center justify-between gap-3 border-t border-line pt-4">
                      <Button variant="secondary" onClick={() => setStep(2)}>
                        Quay lại
                      </Button>
                      <Button
                        variant="primary"
                        disabled={startsInMs > 0 || (faceRequired && attempt.status !== 'READY')}
                        loading={startExamMutation.isPending}
                        onClick={() => startExamMutation.mutate()}
                      >
                        <Play className="h-4 w-4" aria-hidden="true" />
                        <span>{startsInMs > 0 ? `Mở lúc ${formatTime(attempt.sessionStartsAt)}` : 'Bắt đầu làm bài'}</span>
                      </Button>
                    </div>
                  </>
                )}
              </div>
            </div>
          </section>
        ) : null}
      </main>
    </div>
  );
}
