import { useCallback, useEffect, useRef, useState } from 'react';
import { useWebcam } from '@/features/face/useWebcam';
import { proctoringApi, type BrowserEventPayload } from './proctoring.api';

interface UseExamProctoringOptions {
  attemptId?: string;
  active: boolean;
  enableBrowserMonitoring: boolean;
  requireFullscreen: boolean;
  enableContinuousAi: boolean;
  aiCheckIntervalSeconds: number;
}

/**
 * Monitors browser signals (visibility, focus, fullscreen, clipboard, contextmenu, shortcuts,
 * DevTools heuristic, online/offline, camera track ended) and periodic AI frames inside ExamShell.
 * Batches events every 5s with monotonic sequenceNo to avoid request storms.
 */
export function useExamProctoring({
  attemptId,
  active,
  enableBrowserMonitoring,
  requireFullscreen,
  enableContinuousAi,
  aiCheckIntervalSeconds,
}: UseExamProctoringOptions) {
  const { videoRef, state: cameraState, errorMessage: cameraError, startCamera, stopCamera, captureFrame } = useWebcam();

  const [isFullscreen, setIsFullscreen] = useState<boolean>(() => Boolean(document.fullscreenElement));
  const [cameraTrackLost, setCameraTrackLost] = useState(false);

  const queueRef = useRef<BrowserEventPayload[]>([]);
  const seqRef = useRef<number>(Date.now());
  const hiddenAtRef = useRef<number | null>(null);
  const blurredAtRef = useRef<number | null>(null);
  const flushingRef = useRef(false);
  const lastFlushMsRef = useRef<number>(0);
  const aiBusyRef = useRef(false);

  const flushEvents = useCallback(
    async (forceImmediate = false) => {
      if (!attemptId || !active || flushingRef.current) return;
      if (queueRef.current.length === 0) return;
      if (typeof navigator !== 'undefined' && !navigator.onLine) return;

      const now = Date.now();
      if (!forceImmediate && now - lastFlushMsRef.current < 1500) return;

      const batch = queueRef.current.splice(0, 25);
      flushingRef.current = true;
      lastFlushMsRef.current = now;
      try {
        await proctoringApi.sendEventsBatch(attemptId, batch);
      } catch {
        // Put back up to 50 events for next flush
        queueRef.current = [...batch, ...queueRef.current].slice(-50);
      } finally {
        flushingRef.current = false;
      }
    },
    [attemptId, active],
  );

  const enqueueEvent = useCallback(
    (
      eventType: string,
      opts?: { durationMs?: number; metadata?: Record<string, unknown>; immediate?: boolean },
    ) => {
      if (!enableBrowserMonitoring || !attemptId || !active) return;
      seqRef.current += 1;
      queueRef.current.push({
        eventType,
        clientTimestamp: new Date().toISOString(),
        durationMs: opts?.durationMs,
        sequenceNo: seqRef.current,
        metadata: opts?.metadata,
      });
      if (queueRef.current.length > 80) {
        queueRef.current = queueRef.current.slice(-80);
      }
      if (opts?.immediate) {
        void flushEvents(true);
      }
    },
    [enableBrowserMonitoring, attemptId, active, flushEvents],
  );

  const sendPeriodicFrame = useCallback(
    async (triggerReason: string) => {
      if (!attemptId || !active || !enableContinuousAi || aiBusyRef.current) return;
      if (typeof navigator !== 'undefined' && !navigator.onLine) return;

      const frame = captureFrame(480, 0.75);
      if (!frame) return;

      aiBusyRef.current = true;
      try {
        const res = await proctoringApi.sendAiFrame(attemptId, frame, triggerReason);
        if (res.confirmationRequired) {
          // Anti-false-positive confirmation sample after 3 seconds
          window.setTimeout(() => {
            void sendPeriodicFrame('MISMATCH_CONFIRMATION');
          }, 3000);
        }
      } catch {
        // Silent resilience: AI interruption never disrupts exam taking
      } finally {
        aiBusyRef.current = false;
      }
    },
    [attemptId, active, enableContinuousAi, captureFrame],
  );

  // 1. Browser event listeners
  useEffect(() => {
    if (!active || !enableBrowserMonitoring || !attemptId) return;

    const onVisibility = () => {
      if (document.hidden) {
        hiddenAtRef.current = Date.now();
        enqueueEvent('TAB_HIDDEN', { immediate: true });
      } else {
        const dur = hiddenAtRef.current ? Date.now() - hiddenAtRef.current : undefined;
        hiddenAtRef.current = null;
        enqueueEvent('TAB_VISIBLE', { durationMs: dur });
        if (enableContinuousAi) {
          void sendPeriodicFrame('TAB_RETURN');
        }
      }
    };

    const onBlur = () => {
      blurredAtRef.current = Date.now();
      enqueueEvent('WINDOW_BLUR');
    };

    const onFocus = () => {
      const dur = blurredAtRef.current ? Date.now() - blurredAtRef.current : undefined;
      blurredAtRef.current = null;
      enqueueEvent('WINDOW_FOCUS', { durationMs: dur });
    };

    const onFullscreen = () => {
      const fs = Boolean(document.fullscreenElement);
      setIsFullscreen(fs);
      if (!fs) {
        enqueueEvent('FULLSCREEN_EXIT', { immediate: true });
      }
    };

    const onCopy = () => enqueueEvent('COPY');
    const onCut = () => enqueueEvent('CUT');
    const onPaste = () => enqueueEvent('PASTE');
    const onContextMenu = (e: MouseEvent) => {
      e.preventDefault();
      enqueueEvent('CONTEXT_MENU');
    };

    const onKeyDown = (e: KeyboardEvent) => {
      const risky =
        e.key === 'F12' ||
        (e.ctrlKey && e.shiftKey && ['I', 'J', 'C'].includes(e.key.toUpperCase())) ||
        (e.ctrlKey && e.key.toUpperCase() === 'U');
      if (risky) {
        enqueueEvent('RESTRICTED_SHORTCUT', {
          metadata: { key: e.key, ctrl: e.ctrlKey, shift: e.shiftKey },
        });
      }
    };

    const onOnline = () => enqueueEvent('ONLINE');
    const onOffline = () => enqueueEvent('OFFLINE');
    const onBeforeUnload = () => {
      enqueueEvent('PAGE_RELOAD');
    };

    document.addEventListener('visibilitychange', onVisibility);
    window.addEventListener('blur', onBlur);
    window.addEventListener('focus', onFocus);
    document.addEventListener('fullscreenchange', onFullscreen);
    document.addEventListener('copy', onCopy);
    document.addEventListener('cut', onCut);
    document.addEventListener('paste', onPaste);
    document.addEventListener('contextmenu', onContextMenu);
    window.addEventListener('keydown', onKeyDown);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    window.addEventListener('beforeunload', onBeforeUnload);

    // Periodic 5s batch flush + lightweight DevTools viewport delta heuristic
    let devToolsFlagged = false;
    const flushInterval = window.setInterval(() => {
      const widthGap = Math.abs(window.outerWidth - window.innerWidth);
      const heightGap = Math.abs(window.outerHeight - window.innerHeight);
      if ((widthGap > 220 || heightGap > 220) && !devToolsFlagged) {
        devToolsFlagged = true;
        enqueueEvent('DEVTOOLS_HEURISTIC', {
          metadata: { widthGap, heightGap, isHeuristic: true },
        });
      } else if (widthGap <= 160 && heightGap <= 160) {
        devToolsFlagged = false;
      }
      void flushEvents(false);
    }, 5000);

    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('blur', onBlur);
      window.removeEventListener('focus', onFocus);
      document.removeEventListener('fullscreenchange', onFullscreen);
      document.removeEventListener('copy', onCopy);
      document.removeEventListener('cut', onCut);
      document.removeEventListener('paste', onPaste);
      document.removeEventListener('contextmenu', onContextMenu);
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
      window.removeEventListener('beforeunload', onBeforeUnload);
      window.clearInterval(flushInterval);
      void flushEvents(true);
    };
  }, [active, enableBrowserMonitoring, attemptId, enableContinuousAi, enqueueEvent, flushEvents, sendPeriodicFrame]);

  // 2. Continuous AI webcam lifecycle & periodic sampling
  useEffect(() => {
    if (!active || !enableContinuousAi || !attemptId) return;

    let cancelled = false;
    void startCamera().then((ok) => {
      if (cancelled || !ok) return;
      const stream = videoRef.current?.srcObject as MediaStream | null;
      const track = stream?.getVideoTracks()[0];
      if (track) {
        setCameraTrackLost(false);
        track.onended = () => {
          setCameraTrackLost(true);
          enqueueEvent('CAMERA_TRACK_ENDED', { immediate: true });
        };
      }
    });

    const intervalMs = Math.max(15, aiCheckIntervalSeconds || 45) * 1000;
    const timer = window.setInterval(() => {
      void sendPeriodicFrame('PERIODIC');
    }, intervalMs);

    return () => {
      cancelled = true;
      window.clearInterval(timer);
      stopCamera();
    };
  }, [active, enableContinuousAi, attemptId, aiCheckIntervalSeconds, startCamera, stopCamera, videoRef, enqueueEvent, sendPeriodicFrame]);

  const requestFullscreenMode = useCallback(async () => {
    try {
      if (!document.fullscreenElement && document.documentElement.requestFullscreen) {
        await document.documentElement.requestFullscreen();
      }
    } catch {
      // User or browser declined fullscreen
    }
  }, []);

  return {
    videoRef,
    cameraState,
    cameraError,
    cameraTrackLost,
    isFullscreen,
    requireFullscreen,
    requestFullscreenMode,
    restartCamera: startCamera,
  };
}
