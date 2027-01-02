import { useCallback, useEffect, useRef, useState } from 'react';

export type CameraState = 'idle' | 'starting' | 'ready' | 'error';

function mapCameraError(err: unknown): string {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    return 'Trình duyệt hiện tại không hỗ trợ truy cập camera. Vui lòng dùng Chrome hoặc Edge phiên bản mới.';
  }
  const name = err instanceof DOMException ? err.name : '';
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
    return 'Trình duyệt chưa được cấp quyền camera. Hãy cho phép quyền camera trên thanh địa chỉ rồi thử lại.';
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError') {
    return 'Không tìm thấy thiết bị webcam trên máy tính này.';
  }
  if (name === 'NotReadableError' || name === 'TrackStartError') {
    return 'Camera đang được sử dụng bởi ứng dụng khác. Vui lòng đóng ứng dụng đó và thử lại.';
  }
  return 'Không thể khởi động camera. Vui lòng kiểm tra kết nối webcam và thử lại.';
}

function stopTracks(stream: MediaStream | null) {
  stream?.getTracks().forEach((track) => track.stop());
}

export function useWebcam() {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  // Bumped by every start, stop and unmount, so a stream granted too late is released instead of left on.
  const startTokenRef = useRef(0);
  const [state, setState] = useState<CameraState>('idle');
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const stopCamera = useCallback(() => {
    startTokenRef.current += 1;
    stopTracks(streamRef.current);
    streamRef.current = null;
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setState('idle');
  }, []);

  const startCamera = useCallback(async () => {
    setErrorMessage(null);
    if (streamRef.current && streamRef.current.getVideoTracks().some((t) => t.readyState === 'live')) {
      if (videoRef.current && videoRef.current.srcObject !== streamRef.current) {
        videoRef.current.srcObject = streamRef.current;
        await videoRef.current.play().catch(() => {});
      }
      setState('ready');
      return true;
    }

    startTokenRef.current += 1;
    const token = startTokenRef.current;
    setState('starting');
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new DOMException('Unsupported', 'NotFoundError');
      }
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          width: { ideal: 640 },
          height: { ideal: 480 },
          facingMode: 'user',
        },
        audio: false,
      });
      if (token !== startTokenRef.current) {
        stopTracks(stream);
        return false;
      }
      streamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play();
      }
      setState('ready');
      return true;
    } catch (err) {
      if (token !== startTokenRef.current) return false;
      setErrorMessage(mapCameraError(err));
      setState('error');
      return false;
    }
  }, []);

  useEffect(() => {
    return () => {
      startTokenRef.current += 1;
      stopTracks(streamRef.current);
      streamRef.current = null;
    };
  }, []);

  const captureFrame = useCallback((maxDim = 640, quality = 0.8): string | null => {
    const video = videoRef.current;
    if (!video || video.readyState < 2 || video.videoWidth === 0 || video.videoHeight === 0) {
      return null;
    }
    const vw = video.videoWidth;
    const vh = video.videoHeight;
    const scale = Math.min(1, maxDim / Math.max(vw, vh));
    const w = Math.max(1, Math.round(vw * scale));
    const h = Math.max(1, Math.round(vh * scale));

    const canvas = document.createElement('canvas');
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.drawImage(video, 0, 0, w, h);
    return canvas.toDataURL('image/jpeg', quality);
  }, []);

  const captureBurst = useCallback(
    async (count = 6, intervalMs = 360, onProgress?: (captured: number, total: number) => void): Promise<string[]> => {
      const frames: string[] = [];
      for (let i = 0; i < count; i++) {
        const frame = captureFrame(640, 0.8);
        if (frame) {
          frames.push(frame);
          onProgress?.(frames.length, count);
        }
        if (i < count - 1) {
          await new Promise((resolve) => window.setTimeout(resolve, intervalMs));
        }
      }
      return frames;
    },
    [captureFrame],
  );

  return {
    videoRef,
    state,
    errorMessage,
    startCamera,
    stopCamera,
    captureFrame,
    captureBurst,
  };
}
