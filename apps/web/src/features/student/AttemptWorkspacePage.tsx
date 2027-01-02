import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Camera, ChevronLeft, ChevronRight, Flag, Maximize2, Send } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { ExamShell, type SaveSyncState } from '@/app/layouts/ExamShell';
import { Button, Checkbox, Dialog, ErrorState, InlineAlert, LoadingState, Radio, StatusTag, useToast } from '@/components/ui';
import {
  attemptsApi,
  pendingAnswerQueue,
  type AttemptWorkspace,
  type PendingAnswerOp,
} from '@/features/attempts/attempts.api';
import { createAttemptControlStompClient, type StudentControlCommandMessage } from '@/features/control/control.api';
import { ReverifyDialog } from '@/features/face/ReverifyDialog';
import { useExamProctoring } from '@/features/proctoring/useExamProctoring';
import { questionsApi, type QuestionAttachmentView } from '@/features/questions/questions.api';
import { authTokenStore } from '@/lib/auth-storage';
import { cn } from '@/lib/cn';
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

function isAccessLockedCode(code: string): boolean {
  return code === 'SESSION_ACCESS_LOCKED' || code === 'STUDENT_NOT_IN_SESSION';
}

function QuestionImage({ attachment }: { attachment: QuestionAttachmentView }) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [loadRound, setLoadRound] = useState(0);

  useEffect(() => {
    let active = true;
    let objUrl: string | null = null;
    questionsApi.fetchAttachmentBlobUrl(attachment.id).then(
      (u) => {
        if (active) {
          objUrl = u;
          setUrl(u);
        } else {
          URL.revokeObjectURL(u);
        }
      },
      () => {
        if (active) setFailed(true);
      },
    );
    return () => {
      active = false;
      if (objUrl) URL.revokeObjectURL(objUrl);
    };
  }, [attachment.id, loadRound]);

  const reload = () => {
    setFailed(false);
    setUrl(null);
    setLoadRound((n) => n + 1);
  };

  if (failed) {
    return (
      <InlineAlert
        tone="warning"
        message="Không tải được hình ảnh của câu hỏi."
        className="w-full max-w-md"
        action={
          <Button size="row" onClick={reload}>
            Tải lại
          </Button>
        }
      />
    );
  }
  if (!url) {
    return (
      <div className="w-full max-w-md">
        <LoadingState message="Đang tải hình ảnh..." />
      </div>
    );
  }
  return (
    <img
      src={url}
      alt={attachment.fileName}
      onError={() => setFailed(true)}
      className="max-h-[420px] max-w-full border border-line object-contain"
    />
  );
}

interface QuestionNumbersProps {
  title: string;
  items: { index: number; displayOrder: number }[];
  /** Left out when the session does not allow going back to earlier questions. */
  onJump?: (index: number) => void;
}

function QuestionNumbers({ title, items, onJump }: QuestionNumbersProps) {
  if (items.length === 0) return null;
  return (
    <div className="space-y-1.5">
      <div className="text-[12px] leading-4 text-muted">{title}</div>
      {onJump ? (
        <div className="flex flex-wrap gap-1.5">
          {items.map((item) => (
            <button
              key={item.index}
              type="button"
              aria-label={`Đến câu ${item.displayOrder}`}
              onClick={() => onJump(item.index)}
              className="h-9 w-9 border border-line-strong bg-page text-[13px] font-medium tabular-nums text-ink hover:bg-hover cursor-pointer transition-colors"
            >
              {item.displayOrder}
            </button>
          ))}
        </div>
      ) : (
        <p className="tabular-nums">{items.map((item) => item.displayOrder).join(', ')}</p>
      )}
    </div>
  );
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
  const [unsavedAtSubmit, setUnsavedAtSubmit] = useState(0);

  // Realtime teacher control states (Phase 8)
  const [pauseNotice, setPauseNotice] = useState<string | null>(null);
  const [teacherBanner, setTeacherBanner] = useState<string | null>(null);
  const [reverify, setReverify] = useState<{ reason: string | null } | null>(null);
  const [reverifyOpen, setReverifyOpen] = useState(false);
  const [reverifyRound, setReverifyRound] = useState(0);
  const [accessLocked, setAccessLocked] = useState(false);

  const deadlineMsRef = useRef<number | null>(null);
  const serverOffsetMsRef = useRef<number>(0);
  const serverVersionsRef = useRef<Record<string, number>>({});
  const sequenceRef = useRef<number>(Date.now());
  const debounceTimerRef = useRef<number | null>(null);
  const flushRunRef = useRef<Promise<void> | null>(null);
  const workspaceLoadedRef = useRef<boolean>(false);
  // Re-verification requests are told apart by the time the server recorded them.
  const openedReverifyRef = useRef<number | null>(null);
  const settledReverifyRef = useRef<number | null>(null);
  const questionSectionRef = useRef<HTMLElement | null>(null);

  // While paused the server keeps the old deadline and freezes the remaining time instead.
  const applyServerTimer = useCallback((
    serverNowIso: string,
    deadlineIso: string | null,
    fallbackRemaining: number,
    status: string,
  ) => {
    const serverNowMs = Date.parse(serverNowIso);
    if (!Number.isNaN(serverNowMs)) {
      serverOffsetMsRef.current = serverNowMs - Date.now();
    }
    if (deadlineIso && status !== 'PAUSED') {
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

  // The dialog opens once per request; closing it leaves a banner until the server settles the request.
  // A heartbeat answered late may still carry a request that has been settled since.
  const syncReverify = useCallback((requestedAt: string | null, reason: string | null) => {
    const request = requestedAt === null ? null : Date.parse(requestedAt);
    if (request !== null) {
      if (request === settledReverifyRef.current) return;
      if (request !== openedReverifyRef.current) {
        openedReverifyRef.current = request;
        setReverifyRound((n) => n + 1);
        setReverifyOpen(true);
      }
    }
    setReverify(request === null ? null : { reason });
  }, []);

  const leftAttemptRef = useRef<string | null>(null);

  /** The attempt was replaced or voided: nothing on this page can be used any more. */
  const leaveEndedAttempt = useCallback(
    (status: string, message?: string | null) => {
      if (!attemptId || leftAttemptRef.current === attemptId) return;
      leftAttemptRef.current = attemptId;
      pendingAnswerQueue.clear(attemptId);
      if (status === 'VOIDED') {
        notify(message ?? 'Trạng thái lượt thi đã thay đổi. Vui lòng liên hệ giám thị.', 'danger');
      } else {
        notify(message ?? 'Giảng viên đã cấp lượt thi mới cho bạn.', 'warning');
      }
      navigate('/student/sessions', { replace: true });
    },
    [attemptId, navigate, notify],
  );

  /** Sends the queue until it is empty. Callers that arrive during a run wait for that run. */
  const flushPendingQueue = useCallback((): Promise<void> => {
    if (!attemptId) return Promise.resolve();
    if (flushRunRef.current) return flushRunRef.current;

    const flush = async () => {
      // Every reply settles all the operations it was sent, so a further round only carries choices made meanwhile.
      for (let pending = pendingAnswerQueue.load(attemptId); pending.length > 0; pending = pendingAnswerQueue.load(attemptId)) {
        if (typeof navigator !== 'undefined' && !navigator.onLine) {
          setSaveState('offline');
          return;
        }
        const res = await attemptsApi.syncPending(attemptId, pending);
        const settledKeys = new Set<string>();
        let latestSavedIso: string | null = null;
        let hasConflict = false;

        for (const item of res.results) {
          settledKeys.add(item.idempotencyKey);
          if (item.outcome === 'CONFLICT') {
            hasConflict = true;
          } else {
            serverVersionsRef.current[item.examVersionQuestionId] = item.answerVersion;
            latestSavedIso = item.savedAt;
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
          for (const op of pendingAnswerQueue.load(attemptId)) {
            merged[op.examVersionQuestionId] = op.selectedOptionIds;
          }
          setAnswers(merged);
        }

        setSaveState(remaining.length === 0 ? 'saved' : 'pending');
        if (settledKeys.size === 0) return;
      }
    };

    const run = flush()
      .catch((err: unknown) => {
        const userErr = extractUserError(err);
        if (userErr.code === 'NETWORK_OFFLINE' || userErr.code === 'REQUEST_TIMEOUT') {
          setSaveState('offline');
        } else if (userErr.code === 'ATTEMPT_ALREADY_SUBMITTED' || userErr.code === 'ATTEMPT_TIME_EXPIRED') {
          pendingAnswerQueue.clear(attemptId);
          navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        } else if (isAccessLockedCode(userErr.code)) {
          setSaveState('pending');
          setAccessLocked(true);
        } else if (userErr.code === 'ATTEMPT_VOIDED') {
          leaveEndedAttempt('VOIDED');
        } else if (userErr.code === 'ATTEMPT_PAUSED') {
          setSaveState('pending');
        } else {
          setSaveState('pending');
          notify(userErr.message, 'danger');
        }
      })
      .finally(() => {
        flushRunRef.current = null;
      });
    flushRunRef.current = run;
    return run;
  }, [attemptId, leaveEndedAttempt, navigate, notify]);

  const loadWorkspace = useCallback(async () => {
    if (!attemptId) return;
    // A reload keeps the page in place: taking it away would drop the running camera preview.
    if (!workspaceLoadedRef.current) setLoading(true);
    setLoadError(null);
    try {
      const ws = await attemptsApi.reconnect(attemptId);
      if (ws.attempt.status === 'SUBMITTED' || ws.attempt.status === 'AUTO_SUBMITTED') {
        navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        return;
      }
      if (ws.attempt.status === 'RESET') {
        leaveEndedAttempt('RESET');
        return;
      }
      setWorkspace(ws);
      workspaceLoadedRef.current = true;
      setAccessLocked(false);
      syncReverify(ws.attempt.reverifyRequestedAt, ws.attempt.reverifyReason);
      applyServerTimer(ws.attempt.serverNow, ws.attempt.deadlineAt, ws.attempt.remainingSeconds, ws.attempt.status);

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
      if (userErr.code === 'ATTEMPT_VOIDED') {
        leaveEndedAttempt('VOIDED');
        return;
      }
      if (workspaceLoadedRef.current && isAccessLockedCode(userErr.code)) {
        setAccessLocked(true);
        return;
      }
      setLoadError(userErr.message);
    } finally {
      setLoading(false);
    }
  }, [attemptId, applyServerTimer, flushPendingQueue, leaveEndedAttempt, navigate, syncReverify]);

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
        applyServerTimer(hb.serverNow, hb.deadlineAt, hb.remainingSeconds, hb.status);
        syncReverify(hb.reverifyRequestedAt, hb.reverifyReason);
        setAccessLocked(false);
        if (pendingAnswerQueue.load(attemptId).length === 0) setSaveState('saved');
        if (hb.status === 'RESET' || hb.status === 'VOIDED') {
          leaveEndedAttempt(hb.status);
        } else if (hb.status === 'SUBMITTED' || hb.status === 'AUTO_SUBMITTED') {
          pendingAnswerQueue.clear(attemptId);
          navigate(`/student/attempts/${attemptId}/receipt`, { replace: true });
        } else if (hb.status !== workspace.attempt.status) {
          setWorkspace((prev) => (prev ? { ...prev, attempt: { ...prev.attempt, status: hb.status } } : prev));
        }
      } catch (err) {
        const userErr = extractUserError(err);
        if (userErr.code === 'NETWORK_OFFLINE' || userErr.code === 'REQUEST_TIMEOUT') {
          setSaveState('offline');
        } else if (isAccessLockedCode(userErr.code)) {
          setAccessLocked(true);
        }
      }
    }, 15_000);
    return () => window.clearInterval(id);
  }, [attemptId, workspace, applyServerTimer, flushPendingQueue, leaveEndedAttempt, navigate, syncReverify]);

  // Online / Offline listeners for instant honest feedback & auto-reconnect flush
  useEffect(() => {
    if (!attemptId) return;
    const handleOffline = () => {
      setSaveState('offline');
    };
    const handleOnline = async () => {
      setSaveState('pending');
      try {
        const { attempt } = await attemptsApi.reconnect(attemptId);
        if (attempt.status === 'RESET') {
          leaveEndedAttempt('RESET');
          return;
        }
        applyServerTimer(attempt.serverNow, attempt.deadlineAt, attempt.remainingSeconds, attempt.status);
        setWorkspace((prev) => (prev ? { ...prev, attempt: { ...prev.attempt, status: attempt.status } } : prev));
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
  }, [attemptId, applyServerTimer, flushPendingQueue, leaveEndedAttempt]);

  // Realtime STOMP control channel from Teacher Control Center (Phase 8)
  useEffect(() => {
    const token = authTokenStore.getAccessToken();
    if (!attemptId || !token) return;

    const handleCommand = (cmd: StudentControlCommandMessage) => {
      if (cmd.deadlineAt || typeof cmd.remainingSeconds === 'number') {
        applyServerTimer(cmd.serverNow, cmd.deadlineAt, cmd.remainingSeconds ?? 0, cmd.status);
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
          syncReverify(cmd.serverNow, null);
          break;
        case 'REVERIFY_CLOSED':
          settledReverifyRef.current = openedReverifyRef.current;
          setReverify(null);
          setReverifyOpen(false);
          notify(cmd.message ?? 'Giám thị đã xác nhận danh tính của bạn.', 'success');
          break;
        case 'TEACHER_MESSAGE':
          setTeacherBanner(cmd.message ?? 'Giảng viên vừa gửi một thông báo mới.');
          break;
        case 'ATTEMPT_RESET':
          leaveEndedAttempt('RESET', cmd.message);
          break;
        case 'ANSWERS_RESTORED':
          notify(cmd.message ?? 'Giám thị đã khôi phục bài làm của bạn.', 'warning');
          void loadWorkspace();
          break;
        case 'ACCESS_LOCKED':
          setAccessLocked(true);
          break;
        case 'ACCESS_UNLOCKED':
          notify(cmd.message ?? 'Quyền vào ca thi đã được mở lại.', 'success');
          if (workspaceLoadedRef.current) {
            setAccessLocked(false);
            void flushPendingQueue();
          } else {
            void loadWorkspace();
          }
          break;
        case 'ATTEMPT_VOIDED':
          leaveEndedAttempt('VOIDED', cmd.message);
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
  }, [attemptId, applyServerTimer, flushPendingQueue, leaveEndedAttempt, loadWorkspace, navigate, notify, syncReverify]);

  const handleSelectOption = (questionId: string, optionId: string, questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE') => {
    if (!attemptId || accessLocked || workspace?.attempt.status !== 'IN_PROGRESS') return;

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

  const openSubmitDialog = () => {
    setUnsavedAtSubmit(0);
    setSubmitOpen(true);
  };

  const handleSubmit = async (withoutUnsaved = false) => {
    if (!attemptId) return;
    setSubmitting(true);
    try {
      await flushPendingQueue();
      // Submitting ends the attempt, so answers the server does not have yet would be lost: the student decides.
      const unsaved = pendingAnswerQueue.load(attemptId).length;
      if (unsaved > 0 && !withoutUnsaved) {
        setUnsavedAtSubmit(unsaved);
        return;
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

  // The banner sits at the top of the page, which may be out of view on a long question.
  useEffect(() => {
    if (accessLocked) notify('Giám thị đang tạm khóa bài thi của bạn.', 'warning');
  }, [accessLocked, notify]);

  // A new question starts at its top, not at the scroll position left by the previous one.
  useEffect(() => {
    const section = questionSectionRef.current;
    if (section && section.getBoundingClientRect().top < 0) section.scrollIntoView();
  }, [currentIndex]);

  const handleReverifySettled = useCallback(() => {
    settledReverifyRef.current = openedReverifyRef.current;
    setReverify(null);
  }, []);

  const answeredCount = useMemo(
    () => Object.values(answers).filter((arr) => arr.length > 0).length,
    [answers],
  );

  const proctoring = useExamProctoring({
    attemptId,
    active: !loading && !loadError && workspace?.attempt.status === 'IN_PROGRESS' && !accessLocked,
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
  const activeMultiple = activeQ?.questionType === 'MULTIPLE_CHOICE';
  const isPaused = workspace.attempt.status === 'PAUSED';
  const isLocked = isPaused || accessLocked;
  const readyToSubmit = currentIndex >= questions.length - 1 || answeredCount >= questions.length;

  const numbered = questions.map((q, index) => ({ id: q.examVersionQuestionId, index, displayOrder: q.displayOrder }));
  const unanswered = numbered.filter((q) => (answers[q.id]?.length ?? 0) === 0);
  const marked = numbered.filter((q) => markedMap[q.id]);
  const jumpFromSubmit = workspace.attempt.allowBackNavigation
    ? (index: number) => {
        setCurrentIndex(index);
        setSubmitOpen(false);
      }
    : undefined;

  return (
    <ExamShell
      examTitle={workspace.attempt.sessionTitle}
      formattedTimeRemaining={formatClock(remainingSeconds)}
      isTimeCritical={remainingSeconds > 0 && remainingSeconds <= 300}
      saveState={saveState}
      savedAtLabel={savedAtLabel}
      submitAction={
        <Button
          variant={readyToSubmit ? 'primary' : 'secondary'}
          size="sm"
          disabled={isLocked}
          onClick={openSubmitDialog}
        >
          <Send className="h-4 w-4" aria-hidden="true" />
          <span>Nộp bài</span>
        </Button>
      }
    >
      {accessLocked ? (
        <div className="mb-4" data-testid="access-locked-banner">
          <InlineAlert
            tone="danger"
            message="Giám thị đang tạm khóa bài thi của bạn. Các đáp án đã chọn vẫn được giữ nguyên. Vui lòng liên hệ giám thị để tiếp tục."
          />
        </div>
      ) : null}

      {reverify && !accessLocked ? (
        <div className="mb-4" data-testid="reverify-banner">
          <InlineAlert
            tone="warning"
            message="Giám thị yêu cầu xác thực lại khuôn mặt."
            action={
              <Button variant="secondary" size="sm" onClick={() => setReverifyOpen(true)}>
                Xác thực ngay
              </Button>
            }
          />
        </div>
      ) : null}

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
                <Maximize2 className="h-4 w-4" aria-hidden="true" />
                <span>Toàn màn hình</span>
              </Button>
            }
          />
        </div>
      ) : null}

      <div className="mx-auto max-w-6xl grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1fr)_240px]">
        {/* Main Question Area */}
        <section
          ref={questionSectionRef}
          className="scroll-mt-28 border border-line bg-page p-5 flex flex-col justify-between min-h-[460px]"
        >
          {activeQ ? (
            <div className="space-y-4">
              <div className="flex items-center justify-between gap-3 border-b border-line pb-3">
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
                    <Flag className="h-4 w-4" aria-hidden="true" />
                    <span>{markedMap[activeQ.examVersionQuestionId] ? 'Đã đánh dấu' : 'Đánh dấu xem lại'}</span>
                  </Button>
                ) : null}
              </div>

              <div
                id="question-content"
                className="max-w-[72ch] text-[17px] leading-7 text-ink whitespace-pre-wrap break-words"
              >
                {activeQ.content}
              </div>

              {activeQ.attachments.length > 0 ? (
                <div className="flex flex-wrap gap-3">
                  {activeQ.attachments.map((att) => (
                    <QuestionImage key={att.id} attachment={att} />
                  ))}
                </div>
              ) : null}

              <div
                role={activeMultiple ? 'group' : 'radiogroup'}
                aria-labelledby="question-content"
                className="border border-line"
              >
                {activeQ.options.map((opt, idx) => {
                  const checked = activeSelected.includes(opt.optionId);
                  const inputProps = {
                    checked,
                    disabled: isLocked,
                    onChange: () => handleSelectOption(activeQ.examVersionQuestionId, opt.optionId, activeQ.questionType),
                    // Keeps an option reached by keyboard clear of the sticky header and footer.
                    className: 'mt-1 scroll-mt-24 scroll-mb-24',
                  };
                  return (
                    <label
                      key={opt.optionId}
                      className={cn(
                        'focus-row flex items-start gap-3 border-l-2 border-t border-t-line first:border-t-0 px-4 py-3 text-[15px] leading-6 text-ink transition-colors',
                        checked ? 'border-l-primary bg-subtle' : 'border-l-transparent',
                        isLocked ? 'cursor-not-allowed' : 'cursor-pointer',
                        !isLocked && !checked && 'hover:bg-hover',
                      )}
                    >
                      {activeMultiple ? (
                        <Checkbox {...inputProps} />
                      ) : (
                        <Radio name={activeQ.examVersionQuestionId} {...inputProps} />
                      )}
                      <span className="w-5 shrink-0 text-muted">{String.fromCharCode(65 + idx)}.</span>
                      <span className="min-w-0 break-words">{opt.label}</span>
                    </label>
                  );
                })}
              </div>
            </div>
          ) : (
            <div className="text-[13px] text-muted">Không có câu hỏi nào.</div>
          )}

          <div className="sticky bottom-0 mt-5 -mx-5 -mb-5 flex items-center justify-between gap-3 border-t border-line bg-page px-5 py-3">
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
              variant={readyToSubmit ? 'secondary' : 'primary'}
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
        <aside
          className={cn(
            'self-start border border-line bg-page p-4 space-y-3 lg:sticky lg:overflow-y-auto',
            // The offline notice makes the sticky header 37px taller.
            saveState === 'offline'
              ? 'lg:top-[105px] lg:max-h-[calc(100vh-125px)]'
              : 'lg:top-[68px] lg:max-h-[calc(100vh-88px)]',
          )}
        >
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
                  aria-current={isCurrent ? 'true' : undefined}
                  aria-label={`Câu ${q.displayOrder}, ${isAnswered ? 'đã trả lời' : 'chưa trả lời'}${isMarked ? ', đã đánh dấu' : ''}`}
                  onClick={() => setCurrentIndex(idx)}
                  className={cn(
                    'relative h-9 border text-[13px] font-medium tabular-nums transition-colors',
                    isCurrent
                      ? 'border-primary bg-primary text-white'
                      : isAnswered
                        ? 'border-line-strong border-b-2 border-b-primary bg-hover text-ink enabled:hover:bg-line'
                        : 'border-line bg-page text-muted enabled:hover:border-muted enabled:hover:text-ink',
                    'cursor-pointer disabled:cursor-not-allowed',
                  )}
                >
                  {q.displayOrder}
                  {isMarked ? (
                    <span
                      className={cn(
                        'absolute right-0.5 top-0.5 bg-status-warning',
                        isCurrent ? 'h-2 w-2 border border-white' : 'h-1.5 w-1.5',
                      )}
                      aria-hidden="true"
                    />
                  ) : null}
                </button>
              );
            })}
          </div>

          <div className="border-t border-line pt-2.5 text-[12px] leading-4 text-muted space-y-1">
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
                  <div className="flex flex-col items-center gap-1 text-[12px] leading-4 text-muted px-2 text-center">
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
          <>
            <Button variant="secondary" onClick={() => setSubmitOpen(false)}>
              Quay lại làm bài
            </Button>
            {unsavedAtSubmit > 0 ? (
              <Button variant="dangerOutline" disabled={submitting} onClick={() => void handleSubmit(true)}>
                Vẫn nộp bài
              </Button>
            ) : null}
            <Button variant="primary" loading={submitting} onClick={() => void handleSubmit()}>
              {unsavedAtSubmit > 0 ? 'Thử lại' : 'Xác nhận nộp bài'}
            </Button>
          </>
        }
      >
        <div className="space-y-3 text-ink">
          {unsavedAtSubmit > 0 ? (
            <InlineAlert
              tone="danger"
              message={`Còn ${unsavedAtSubmit} câu chưa lưu được lên máy chủ nên bài chưa được nộp. Hãy kiểm tra mạng rồi thử lại. Nếu vẫn nộp bây giờ, các câu này sẽ không được tính.`}
            />
          ) : null}
          <p>
            Bạn đã trả lời <strong>{answeredCount}/{questions.length}</strong> câu hỏi.
          </p>
          {answeredCount < questions.length ? (
            <InlineAlert
              tone="warning"
              message={`Còn ${questions.length - answeredCount} câu hỏi chưa chọn đáp án.`}
            />
          ) : null}
          <QuestionNumbers title="Chưa trả lời" items={unanswered} onJump={jumpFromSubmit} />
          <QuestionNumbers title="Đánh dấu xem lại" items={marked} onJump={jumpFromSubmit} />
          <p className="text-muted">Sau khi nộp bài, bạn sẽ không thể chỉnh sửa đáp án nữa.</p>
        </div>
      </Dialog>

      {reverifyOpen && attemptId ? (
        <ReverifyDialog
          key={reverifyRound}
          attemptId={attemptId}
          reason={reverify?.reason ?? null}
          onSettled={handleReverifySettled}
          onClose={() => setReverifyOpen(false)}
        />
      ) : null}
    </ExamShell>
  );
}
