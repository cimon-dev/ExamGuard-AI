import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Camera, ChevronLeft, ChevronRight, Flag, Maximize2, Send } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { ExamShell, type SaveSyncState } from '@/app/layouts/ExamShell';
import { Button, Checkbox, Dialog, ErrorState, InlineAlert, LoadingState, StatusTag, useToast } from '@/components/ui';
import {
  attemptsApi,
  pendingAnswerQueue,
  type AttemptWorkspace,
  type PendingAnswerOp,
} from '@/features/attempts/attempts.api';
import { createAttemptControlStompClient, type StudentControlCommandMessage } from '@/features/control/control.api';
import { faceApi, type FaceChallengeResponse } from '@/features/face/face.api';
import { useExamProctoring } from '@/features/proctoring/useExamProctoring';
import { questionsApi, type QuestionAttachmentView } from '@/features/questions/questions.api';
import { authTokenStore } from '@/lib/auth-storage';
import { extractUserError } from '@/lib/error-messages';
import { createIdempotencyKey } from '@/lib/http';

function formatClock(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  return hrs > 0 ? `${pad(hrs)}:${pad(mins)}:${pad(secs)}` : `${pad(mins)}:${pad(secs)}`;
}

function formatSavedTime(iso: string): string {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

function QuestionImage({ attachment }: { attachment: QuestionAttachmentView }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    let objUrl: string | null = null;
    void questionsApi.fetchAttachmentBlobUrl(attachment.id).then((u) => {
      if (active) {
        objUrl = u;
        setUrl(u);
      } else {
        URL.revokeObjectURL(u);
      }
    });
    return () => {
      active = false;
      if (objUrl) URL.revokeObjectURL(objUrl);
    };
  }, [attachment.id]);

  if (!url) return null;
  return <img src={url} alt={attachment.fileName} className="max-h-56 max-w-md border border-line object-contain" />;
}

export function AttemptWorkspacePage() {
  const { attemptId } = useParams<{ attemptId: string }>();
  const navigate = useNavigate();
  const { notify } = useToast();

  const [workspace, setWorkspace] = useState<AttemptWorkspace | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [currentIndex, setCurrentIndex] = useState(0);
  const [answers, setAnswers] = useState<Record<string, string[]>>({});
  const [markedMap, setMarkedMap] = useState<Record<string, boolean>>({});
  const [saveState, setSaveState] = useState<SaveSyncState>('saved');
  const [savedAtLabel, setSavedAtLabel] = useState<string | undefined>(undefined);
  const [remainingSeconds, setRemainingSeconds] = useState<number>(0);

  const [submitOpen, setSubmitOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  // Realtime teacher control states (Phase 8)
  const [pauseNotice, setPauseNotice] = useState<string | null>(null);
  const [teacherBanner, setTeacherBanner] = useState<string | null>(null);
  const [reverifyOpen, setReverifyOpen] = useState(false);
  const [reverifyMessage, setReverifyMessage] = useState<string | null>(null);
  const [reverifyChallenge, setReverifyChallenge] = useState<FaceChallengeResponse | null>(null);
  const [reverifyLoading, setReverifyLoading] = useState(false);
  const [reverifyError, setReverifyError] = useState<string | null>(null);

  const deadlineMsRef = useRef<number | null>(null);
  const serverOffsetMsRef = useRef<number>(0);
  const serverVersionsRef = useRef<Record<string, number>>({});
  const sequenceRef = useRef<number>(Date.now());
  const debounceTimerRef = useRef<number | null>(null);
  const flushingRef = useRef<boolean>(false);

  const applyServerTimer = useCallback((serverNowIso: string, deadlineIso: string | null, fallbackRemaining: number) => {
    const serverNowMs = Date.parse(serverNowIso);
    if (!Number.isNaN(serverNowMs)) {
      serverOffsetMsRef.current = serverNowMs - Date.now();
    }
    if (deadlineIso) {
      const dl = Date.parse(deadlineIso);
      if (!Number.isNaN(dl)) {
        deadlineMsRef.current = dl;
        const rem = Math.max(0, Math.floor((dl - (Date.now() + serverOffsetMsRef.current)) / 1000));
        setRemainingSeconds(rem);
        return;
      }
    }
    setRemainingSeconds(Math.max(0, fallbackRemaining));
  }, []);

  const flushPendingQueue = useCallback(async () => {
    if (!attemptId || flushingRef.current) return;
    const pending = pendingAnswerQueue.load(attemptId);
    if (pending.length === 0) return;

    if (typeof navigator !== 'undefined' && !navigator.onLine) {
      setSaveState('offline');
      return;
    }

    flushingRef.current = true;
    try {
      const res = await attemptsApi.syncPending(attemptId, pending);
      const settledKeys = new Set<string>();
      let latestSavedIso: string | null = null;
      let hasConflict = false;

      for (const item of res.results) {
        if (item.outcome === 'SAVED' || item.outcome === 'DEDUPLICATED') {
          settledKeys.add(item.idempotencyKey);
          serverVersionsRef.current[item.examVersionQuestionId] = item.answerVersion;
          latestSavedIso = item.savedAt;
        } else if (item.outcome === 'CONFLICT') {
          settledKeys.add(item.idempotencyKey);
          hasConflict = true;
        }
      }

      const remaining = pendingAnswerQueue.removeKeys(attemptId, settledKeys);
      if (latestSavedIso) {
        setSavedAtLabel(formatSavedTime(latestSavedIso));
      }

      if (res.attemptStatus === 'SUBMITTED' || res.attemptStatus === 'AUTO_SUBMITTED') {
        pendingAnswerQueue.clear(attemptId);
        navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        return;
      }

      if (hasConflict) {
        notify('Phát hiện xung đột đồng bộ bài làm. Hệ thống đã tải lại bản mới nhất từ máy chủ.', 'warning');
        const fresh = await attemptsApi.getWorkspace(attemptId);
        setWorkspace(fresh);
        const merged: Record<string, string[]> = {};
        for (const [qId, ans] of Object.entries(fresh.savedAnswers)) {
          merged[qId] = ans.selectedOptionIds;
          serverVersionsRef.current[qId] = ans.answerVersion;
        }
        setAnswers(merged);
      }

      setSaveState(remaining.length === 0 ? 'saved' : 'pending');
    } catch (err) {
      const userErr = extractUserError(err);
      if (userErr.code === 'NETWORK_OFFLINE' || userErr.code === 'REQUEST_TIMEOUT') {
        setSaveState('offline');
      } else if (userErr.code === 'ATTEMPT_ALREADY_SUBMITTED' || userErr.code === 'ATTEMPT_TIME_EXPIRED') {
        pendingAnswerQueue.clear(attemptId);
        navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
      } else {
        setSaveState('pending');
        notify(userErr.message, 'danger');
      }
    } finally {
      flushingRef.current = false;
    }
  }, [attemptId, navigate, notify]);

  const loadWorkspace = useCallback(async () => {
    if (!attemptId) return;
    setLoading(true);
    setLoadError(null);
    try {
      const ws = await attemptsApi.reconnect(attemptId);
      if (ws.attempt.status === 'SUBMITTED' || ws.attempt.status === 'AUTO_SUBMITTED') {
        navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        return;
      }
      setWorkspace(ws);
      applyServerTimer(ws.attempt.serverNow, ws.attempt.deadlineAt, ws.attempt.remainingSeconds);

      const initialAnswers: Record<string, string[]> = {};
      let lastSaved: string | undefined;
      for (const [qId, ans] of Object.entries(ws.savedAnswers)) {
        initialAnswers[qId] = ans.selectedOptionIds;
        serverVersionsRef.current[qId] = ans.answerVersion;
        if (!lastSaved || ans.savedAt > lastSaved) lastSaved = ans.savedAt;
      }

      // Overlay any locally queued unsynced operations surviving reload
      const queued = pendingAnswerQueue.load(attemptId);
      for (const op of queued) {
        initialAnswers[op.examVersionQuestionId] = op.selectedOptionIds;
      }

      const initialMarked: Record<string, boolean> = {};
      for (const q of ws.questions) {
        initialMarked[q.examVersionQuestionId] = q.markedForReview;
      }

      setAnswers(initialAnswers);
      setMarkedMap(initialMarked);
      if (lastSaved) setSavedAtLabel(formatSavedTime(lastSaved));

      if (queued.length > 0) {
        setSaveState(navigator.onLine ? 'pending' : 'offline');
        if (navigator.onLine) {
          void flushPendingQueue();
        }
      } else {
        setSaveState(navigator.onLine ? 'saved' : 'offline');
      }
    } catch (err) {
      const userErr = extractUserError(err);
      if (userErr.code === 'ATTEMPT_ALREADY_SUBMITTED' || userErr.code === 'ATTEMPT_TIME_EXPIRED') {
        navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        return;
      }
      setLoadError(userErr.message);
    } finally {
      setLoading(false);
    }
  }, [attemptId, applyServerTimer, flushPendingQueue, navigate]);

  useEffect(() => {
    void loadWorkspace();
  }, [loadWorkspace]);

  // 1-second authoritative display ticker
  useEffect(() => {
    const id = window.setInterval(() => {
      if (deadlineMsRef.current !== null && workspace?.attempt.status === 'IN_PROGRESS') {
        const rem = Math.max(0, Math.floor((deadlineMsRef.current - (Date.now() + serverOffsetMsRef.current)) / 1000));
        setRemainingSeconds(rem);
      }
    }, 1000);
    return () => window.clearInterval(id);
  }, [workspace?.attempt.status]);

  // 15-second server heartbeat + pending queue checkpoint
  useEffect(() => {
    if (!attemptId || !workspace) return;
    const id = window.setInterval(async () => {
      if (!navigator.onLine) {
        setSaveState('offline');
        return;
      }
      if (pendingAnswerQueue.load(attemptId).length > 0) {
        await flushPendingQueue();
      }
      try {
        const hb = await attemptsApi.heartbeat(attemptId);
        applyServerTimer(hb.serverNow, hb.deadlineAt, hb.remainingSeconds);
        if (hb.status === 'SUBMITTED' || hb.status === 'AUTO_SUBMITTED') {
          pendingAnswerQueue.clear(attemptId);
          navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        } else if (hb.status !== workspace.attempt.status) {
          setWorkspace((prev) => (prev ? { ...prev, attempt: { ...prev.attempt, status: hb.status } } : prev));
        }
      } catch (err) {
        const userErr = extractUserError(err);
        if (userErr.code === 'NETWORK_OFFLINE' || userErr.code === 'REQUEST_TIMEOUT') {
          setSaveState('offline');
        }
      }
    }, 15_000);
    return () => window.clearInterval(id);
  }, [attemptId, workspace, applyServerTimer, flushPendingQueue, navigate]);

  // Online / Offline listeners for instant honest feedback & auto-reconnect flush
  useEffect(() => {
    if (!attemptId) return;
    const handleOffline = () => {
      setSaveState('offline');
    };
    const handleOnline = async () => {
      setSaveState('pending');
      try {
        const ws = await attemptsApi.reconnect(attemptId);
        applyServerTimer(ws.attempt.serverNow, ws.attempt.deadlineAt, ws.attempt.remainingSeconds);
      } catch {
        // Ignore transient failure; flushPendingQueue will handle retries
      }
      await flushPendingQueue();
      if (pendingAnswerQueue.load(attemptId).length === 0) {
        setSaveState('saved');
      }
    };
    window.addEventListener('offline', handleOffline);
    window.addEventListener('online', handleOnline);
    return () => {
      window.removeEventListener('offline', handleOffline);
      window.removeEventListener('online', handleOnline);
    };
  }, [attemptId, applyServerTimer, flushPendingQueue]);

  // Realtime STOMP control channel from Teacher Control Center (Phase 8)
  useEffect(() => {
    const token = authTokenStore.getAccessToken();
    if (!attemptId || !token) return;

    const handleCommand = (cmd: StudentControlCommandMessage) => {
      if (cmd.deadlineAt || typeof cmd.remainingSeconds === 'number') {
        applyServerTimer(cmd.serverNow, cmd.deadlineAt, cmd.remainingSeconds ?? 0);
      }

      switch (cmd.command) {
        case 'TIMER_UPDATED':
          notify(cmd.message ?? 'Thời gian làm bài đã được cập nhật.', 'info');
          break;
        case 'ATTEMPT_PAUSED':
          setPauseNotice(cmd.message ?? 'Bài thi đang tạm dừng theo yêu cầu của giám thị.');
          setWorkspace((prev) => (prev ? { ...prev, attempt: { ...prev.attempt, status: 'PAUSED' } } : prev));
          notify('Bài thi đang tạm dừng. Đồng hồ đã giữ nguyên.', 'warning');
          break;
        case 'ATTEMPT_RESUMED':
          setPauseNotice(null);
          setWorkspace((prev) => (prev ? { ...prev, attempt: { ...prev.attempt, status: 'IN_PROGRESS' } } : prev));
          notify(cmd.message ?? 'Bài thi đã được tiếp tục và cộng bù thời gian tạm dừng.', 'success');
          break;
        case 'FORCE_SUBMITTED':
          pendingAnswerQueue.clear(attemptId);
          notify('Giám thị đã thu bài thi của bạn.', 'warning');
          navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
          break;
        case 'ATTEMPT_RESHUFFLED':
          notify('Đề thi vừa được cập nhật thứ tự hiển thị. Các đáp án đã chọn vẫn được giữ nguyên.', 'info');
          void loadWorkspace();
          break;
        case 'FORCE_REVERIFY':
          setReverifyMessage(cmd.message ?? 'Giám thị yêu cầu bạn thực hiện xác thực khuôn mặt lại.');
          setReverifyChallenge(null);
          setReverifyError(null);
          setReverifyOpen(true);
          break;
        case 'TEACHER_MESSAGE':
          setTeacherBanner(cmd.message ?? 'Giảng viên vừa gửi một thông báo mới.');
          break;
        case 'ATTEMPT_RESET':
          pendingAnswerQueue.clear(attemptId);
          notify(cmd.message ?? 'Giảng viên đã cấp lượt thi mới cho bạn.', 'warning');
          navigate('/student/sessions', { replace: true });
          break;
        case 'ATTEMPT_VOIDED':
        case 'ACCESS_LOCKED':
          pendingAnswerQueue.clear(attemptId);
          notify(cmd.message ?? 'Trạng thái lượt thi đã thay đổi. Vui lòng liên hệ giám thị.', 'danger');
          navigate('/student/sessions', { replace: true });
          break;
      }
    };

    const client = createAttemptControlStompClient({
      accessToken: token,
      attemptId,
      onCommand: handleCommand,
    });
    client.activate();
    return () => {
      void client.deactivate();
    };
  }, [attemptId, applyServerTimer, loadWorkspace, navigate, notify]);

  const handleStartReverifyChallenge = async () => {
    if (!attemptId) return;
    setReverifyLoading(true);
    setReverifyError(null);
    try {
      const ch = await faceApi.createChallenge(attemptId);
      setReverifyChallenge(ch);
    } catch (err) {
      setReverifyError(extractUserError(err).message);
    } finally {
      setReverifyLoading(false);
    }
  };

  const handleSelectOption = (questionId: string, optionId: string, questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE') => {
    if (!attemptId || workspace?.attempt.status !== 'IN_PROGRESS') return;

    const current = answers[questionId] ?? [];
    let nextSelected: string[];
    if (questionType === 'MULTIPLE_CHOICE') {
      nextSelected = current.includes(optionId) ? current.filter((id) => id !== optionId) : [...current, optionId];
    } else {
      nextSelected = [optionId];
    }

    setAnswers((prev) => ({ ...prev, [questionId]: nextSelected }));

    sequenceRef.current += 1;
    const op: PendingAnswerOp = {
      examVersionQuestionId: questionId,
      selectedOptionIds: nextSelected,
      idempotencyKey: createIdempotencyKey(),
      clientSequence: sequenceRef.current,
      expectedAnswerVersion: serverVersionsRef.current[questionId],
    };
    pendingAnswerQueue.enqueue(attemptId, op);

    if (typeof navigator !== 'undefined' && !navigator.onLine) {
      setSaveState('offline');
      return;
    }

    setSaveState('pending');
    if (debounceTimerRef.current) window.clearTimeout(debounceTimerRef.current);
    debounceTimerRef.current = window.setTimeout(() => {
      void flushPendingQueue();
    }, 300);
  };

  const handleToggleMark = async (questionId: string) => {
    if (!attemptId) return;
    const nextVal = !markedMap[questionId];
    setMarkedMap((prev) => ({ ...prev, [questionId]: nextVal }));
    try {
      await attemptsApi.markForReview(attemptId, questionId, nextVal);
    } catch {
      // Non-critical UI flag
    }
  };

  const handleSubmit = async () => {
    if (!attemptId) return;
    setSubmitting(true);
    try {
      if (pendingAnswerQueue.load(attemptId).length > 0) {
        await flushPendingQueue();
      }
      await attemptsApi.submit(attemptId, createIdempotencyKey());
      pendingAnswerQueue.clear(attemptId);
      setSubmitOpen(false);
      navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
    } catch (err) {
      notify(extractUserError(err).message, 'danger');
    } finally {
      setSubmitting(false);
    }
  };

  const answeredCount = useMemo(
    () => Object.values(answers).filter((arr) => arr.length > 0).length,
    [answers],
  );

  const proctoring = useExamProctoring({
    attemptId,
    active: workspace?.attempt.status === 'IN_PROGRESS',
    enableBrowserMonitoring: workspace?.attempt.enableBrowserMonitoring ?? false,
    requireFullscreen: workspace?.attempt.requireFullscreen ?? false,
    enableContinuousAi: workspace?.attempt.enableContinuousAi ?? false,
    aiCheckIntervalSeconds: workspace?.attempt.aiCheckIntervalSeconds ?? 45,
  });

  if (loading) {
    return (
      <div className="min-h-screen bg-page flex items-center justify-center">
        <LoadingState message="Đang tải không gian làm bài..." />
      </div>
    );
  }

  if (loadError || !workspace) {
    return (
      <div className="min-h-screen bg-page p-6">
        <ErrorState message={loadError ?? 'Không thể tải bài thi.'} onRetry={() => void loadWorkspace()} />
      </div>
    );
  }

  const questions = workspace.questions;
  const activeQ = questions[currentIndex];
  const activeSelected = activeQ ? (answers[activeQ.examVersionQuestionId] ?? []) : [];
  const isPaused = workspace.attempt.status === 'PAUSED';

  return (
    <ExamShell
      examTitle={workspace.attempt.sessionTitle}
      formattedTimeRemaining={formatClock(remainingSeconds)}
      isTimeCritical={remainingSeconds > 0 && remainingSeconds <= 300}
      saveState={saveState}
      savedAtLabel={savedAtLabel}
      submitAction={
        <Button variant="primary" size="sm" disabled={isPaused} onClick={() => setSubmitOpen(true)}>
          <Send className="h-3.5 w-3.5" aria-hidden="true" />
          <span>Nộp bài</span>
        </Button>
      }
    >
      {isPaused ? (
        <div className="mb-4" data-testid="attempt-paused-banner">
          <InlineAlert
            tone="warning"
            message={pauseNotice ?? 'Bài thi đang tạm dừng theo yêu cầu của giám thị. Đồng hồ đã được giữ nguyên.'}
          />
        </div>
      ) : null}

      {teacherBanner ? (
        <div className="mb-4" data-testid="teacher-message-banner">
          <InlineAlert
            tone="info"
            message={`Thông báo từ giảng viên: ${teacherBanner}`}
            action={
              <Button variant="ghost" size="sm" onClick={() => setTeacherBanner(null)}>
                Đã hiểu
              </Button>
            }
          />
        </div>
      ) : null}

      {workspace.attempt.requireFullscreen && !proctoring.isFullscreen && !isPaused ? (
        <div className="mb-4">
          <InlineAlert
            tone="info"
            message="Ca thi khuyến nghị chế độ toàn màn hình trong khi làm bài."
            action={
              <Button variant="secondary" size="sm" onClick={() => void proctoring.requestFullscreenMode()}>
                <Maximize2 className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Toàn màn hình</span>
              </Button>
            }
          />
        </div>
      ) : null}

      <div className="mx-auto max-w-6xl grid grid-cols-1 gap-5 lg:grid-cols-12">
        {/* Main Question Area */}
        <section className="lg:col-span-9 border border-line bg-page p-5 flex flex-col justify-between min-h-[460px]">
          {activeQ ? (
            <div className="space-y-4">
              <div className="flex items-center justify-between border-b border-line pb-3">
                <div className="text-[14px] font-semibold text-ink">
                  Câu {activeQ.displayOrder} / {questions.length}
                  <span className="ml-2 text-[12px] font-normal text-muted tabular-nums">({activeQ.points} điểm)</span>
                </div>
                {workspace.attempt.allowReviewBeforeSubmit ? (
                  <Button
                    variant={markedMap[activeQ.examVersionQuestionId] ? 'secondary' : 'ghost'}
                    size="sm"
                    onClick={() => void handleToggleMark(activeQ.examVersionQuestionId)}
                  >
                    <Flag className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>{markedMap[activeQ.examVersionQuestionId] ? 'Đã đánh dấu' : 'Đánh dấu xem lại'}</span>
                  </Button>
                ) : null}
              </div>

              <div className="text-[15px] leading-relaxed text-ink whitespace-pre-wrap">{activeQ.content}</div>

              {activeQ.attachments.length > 0 ? (
                <div className="flex flex-wrap gap-3">
                  {activeQ.attachments.map((att) => (
                    <QuestionImage key={att.id} attachment={att} />
                  ))}
                </div>
              ) : null}

              <div className="space-y-2 pt-2">
                {activeQ.options.map((opt, idx) => {
                  const checked = activeSelected.includes(opt.optionId);
                  return (
                    <label
                      key={opt.optionId}
                      className={`flex items-start gap-3 border p-3 cursor-pointer transition-colors ${
                        checked ? 'border-primary bg-subtle' : 'border-line bg-page hover:bg-subtle'
                      }`}
                    >
                      <Checkbox
                        checked={checked}
                        disabled={isPaused}
                        onChange={() => handleSelectOption(activeQ.examVersionQuestionId, opt.optionId, activeQ.questionType)}
                      />
                      <span className="text-[13px] font-semibold text-muted w-5 shrink-0">
                        {String.fromCharCode(65 + idx)}.
                      </span>
                      <span className="text-[14px] text-ink">{opt.label}</span>
                    </label>
                  );
                })}
              </div>
            </div>
          ) : (
            <div className="text-[13px] text-muted">Không có câu hỏi nào.</div>
          )}

          <div className="mt-6 flex items-center justify-between border-t border-line pt-4">
            <Button
              variant="secondary"
              size="sm"
              disabled={currentIndex <= 0 || !workspace.attempt.allowBackNavigation}
              onClick={() => setCurrentIndex((i) => Math.max(0, i - 1))}
            >
              <ChevronLeft className="h-4 w-4" aria-hidden="true" />
              <span>Câu trước</span>
            </Button>
            <Button
              variant="secondary"
              size="sm"
              disabled={currentIndex >= questions.length - 1}
              onClick={() => setCurrentIndex((i) => Math.min(questions.length - 1, i + 1))}
            >
              <span>Câu tiếp</span>
              <ChevronRight className="h-4 w-4" aria-hidden="true" />
            </Button>
          </div>
        </section>

        {/* Compact Question Navigator */}
        <aside className="lg:col-span-3 border border-line bg-page p-4 space-y-3 self-start">
          <div className="flex items-center justify-between border-b border-line pb-2 text-[13px]">
            <span className="font-medium text-ink">Danh sách câu hỏi</span>
            <span className="tabular-nums text-muted">
              {answeredCount}/{questions.length}
            </span>
          </div>

          <div className="grid grid-cols-5 gap-1.5">
            {questions.map((q, idx) => {
              const isAnswered = (answers[q.examVersionQuestionId]?.length ?? 0) > 0;
              const isMarked = Boolean(markedMap[q.examVersionQuestionId]);
              const isCurrent = idx === currentIndex;
              return (
                <button
                  key={q.examVersionQuestionId}
                  type="button"
                  disabled={!workspace.attempt.allowBackNavigation && idx < currentIndex}
                  onClick={() => setCurrentIndex(idx)}
                  className={`h-9 border text-[13px] font-medium tabular-nums cursor-pointer ${
                    isCurrent
                      ? 'border-primary bg-primary text-white'
                      : isMarked
                        ? 'border-status-warning bg-subtle text-status-warning'
                        : isAnswered
                          ? 'border-line-strong bg-subtle text-ink'
                          : 'border-line bg-page text-muted hover:bg-subtle'
                  }`}
                >
                  {q.displayOrder}
                </button>
              );
            })}
          </div>

          <div className="border-t border-line pt-2.5 text-[11px] text-muted space-y-1">
            <div>Đã trả lời: {answeredCount} câu</div>
            <div>Chưa trả lời: {questions.length - answeredCount} câu</div>
          </div>

          {workspace.attempt.enableContinuousAi ? (
            <div className="border-t border-line pt-3 space-y-2">
              <div className="flex items-center justify-between text-[12px]">
                <span className="font-medium text-ink">Camera giám sát</span>
                <StatusTag
                  tone={proctoring.cameraState === 'ready' && !proctoring.cameraTrackLost ? 'success' : 'warning'}
                  label={proctoring.cameraState === 'ready' && !proctoring.cameraTrackLost ? 'Hoạt động' : 'Tạm ngắt'}
                />
              </div>
              <div className="aspect-[4/3] w-full border border-line bg-subtle overflow-hidden flex items-center justify-center">
                <video
                  ref={proctoring.videoRef}
                  playsInline
                  muted
                  className={`h-full w-full object-cover ${proctoring.cameraState === 'ready' && !proctoring.cameraTrackLost ? 'block' : 'hidden'}`}
                />
                {proctoring.cameraState !== 'ready' || proctoring.cameraTrackLost ? (
                  <div className="flex flex-col items-center gap-1 text-[11px] text-muted px-2 text-center">
                    <Camera className="h-4 w-4 text-muted" aria-hidden="true" />
                    <span>{proctoring.cameraError ?? 'Camera đang tạm ngắt'}</span>
                  </div>
                ) : null}
              </div>
              {proctoring.cameraState !== 'ready' || proctoring.cameraTrackLost ? (
                <Button variant="secondary" size="sm" onClick={() => void proctoring.restartCamera()}>
                  Bật lại camera
                </Button>
              ) : null}
            </div>
          ) : null}
        </aside>
      </div>

      {/* Submit Confirmation Dialog */}
      <Dialog
        open={submitOpen}
        onClose={() => setSubmitOpen(false)}
        title="Xác nhận nộp bài thi"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setSubmitOpen(false)}>
              Quay lại làm bài
            </Button>
            <Button variant="primary" loading={submitting} onClick={() => void handleSubmit()}>
              Xác nhận nộp bài
            </Button>
          </div>
        }
      >
        <div className="space-y-3 text-[13px] text-ink">
          <p>
            Bạn đã trả lời <strong>{answeredCount}/{questions.length}</strong> câu hỏi.
          </p>
          {answeredCount < questions.length ? (
            <InlineAlert
              tone="warning"
              message={`Còn ${questions.length - answeredCount} câu hỏi chưa chọn đáp án.`}
            />
          ) : null}
          <p className="text-muted">Sau khi nộp bài, bạn sẽ không thể chỉnh sửa đáp án nữa.</p>
        </div>
      </Dialog>

      {/* Mid-Exam Reverification Modal triggered by Teacher Control Center */}
      <Dialog
        open={reverifyOpen}
        onClose={() => setReverifyOpen(false)}
        title="Yêu cầu xác thực lại khuôn mặt"
        footer={
          <>
            <Button variant="secondary" onClick={() => setReverifyOpen(false)}>
              Đóng tạm
            </Button>
            {!reverifyChallenge ? (
              <Button
                variant="primary"
                loading={reverifyLoading}
                onClick={() => void handleStartReverifyChallenge()}
              >
                Bắt đầu xác thực lại
              </Button>
            ) : (
              <Button
                variant="primary"
                onClick={() => {
                  notify('Đã ghi nhận yêu cầu xác thực. Tiếp tục giữ khuôn mặt trước camera.', 'info');
                  setReverifyOpen(false);
                }}
              >
                Hoàn tất
              </Button>
            )}
          </>
        }
      >
        <div className="space-y-3 text-[13px] text-ink" data-testid="reverify-dialog-body">
          <InlineAlert
            tone="warning"
            message={reverifyMessage ?? 'Giám thị yêu cầu bạn xác thực lại khuôn mặt giữa giờ.'}
          />
          {reverifyError ? <InlineAlert tone="danger" message={reverifyError} /> : null}
          {reverifyChallenge ? (
            <div className="border border-line bg-subtle p-3 space-y-1">
              <div className="text-[12px] text-muted">Hướng dẫn thử thách:</div>
              <div className="text-[14px] font-semibold text-ink">{reverifyChallenge.instruction}</div>
            </div>
          ) : (
            <p className="text-muted">
              Vui lòng ngồi chính diện trước camera, đảm bảo đủ ánh sáng và bấm &ldquo;Bắt đầu xác thực lại&rdquo;.
            </p>
          )}
        </div>
      </Dialog>
    </ExamShell>
  );
}

