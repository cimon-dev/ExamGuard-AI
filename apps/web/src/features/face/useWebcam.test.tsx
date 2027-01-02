import { act, cleanup, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useWebcam } from './useWebcam';

describe('useWebcam', () => {
  let grant: (stream: MediaStream) => void;
  const stop = vi.fn();
  const stream = { getTracks: () => [{ stop }], getVideoTracks: () => [{ readyState: 'live' }] } as unknown as MediaStream;

  beforeEach(() => {
    stop.mockClear();
    vi.stubGlobal('navigator', {
      ...navigator,
      mediaDevices: { getUserMedia: () => new Promise<MediaStream>((resolve) => (grant = resolve)) },
    });
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
  });

  it('keeps the camera on once it is granted', async () => {
    const { result } = renderHook(() => useWebcam());
    await act(async () => {
      const started = result.current.startCamera();
      grant(stream);
      expect(await started).toBe(true);
    });
    expect(result.current.state).toBe('ready');
    expect(stop).not.toHaveBeenCalled();
  });

  it('turns the camera off when permission arrives after the dialog was closed', async () => {
    const { result, unmount } = renderHook(() => useWebcam());
    let started: Promise<boolean> | undefined;
    act(() => {
      started = result.current.startCamera();
    });
    unmount();
    grant(stream);
    expect(await started).toBe(false);
    expect(stop).toHaveBeenCalledTimes(1);
  });
});
