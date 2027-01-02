import { useCallback, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { extractUserError, isAppUserError, type AppUserError } from '@/lib/error-messages';
import { faceApi, type FaceChallengeResponse, type VerifyFaceResponse } from './face.api';
import type { useWebcam } from './useWebcam';

type Webcam = Pick<ReturnType<typeof useWebcam>, 'startCamera' | 'captureBurst'>;

const MIN_FRAMES = 3;

function captureError(message: string): AppUserError {
  return { code: 'CAMERA_CAPTURE_FAILED', message, fieldErrors: {} };
}

/** One liveness challenge at a time: request it, record the frames, let the server decide. */
export function useFaceVerification({ startCamera, captureBurst }: Webcam, onResult?: (res: VerifyFaceResponse) => void) {
  const [challenge, setChallenge] = useState<FaceChallengeResponse | null>(null);
  const [challengeError, setChallengeError] = useState<AppUserError | null>(null);
  const [verifyError, setVerifyError] = useState<AppUserError | null>(null);
  const [result, setResult] = useState<VerifyFaceResponse | null>(null);
  const [progress, setProgress] = useState<string | null>(null);

  const { mutate: requestChallenge, isPending: challengeLoading } = useMutation({
    mutationFn: (attemptId: string) => {
      setChallengeError(null);
      return faceApi.createChallenge(attemptId);
    },
    onSuccess: setChallenge,
    onError: (err) => setChallengeError(extractUserError(err)),
  });

  const { mutate, isPending: verifying } = useMutation({
    mutationFn: async (current: FaceChallengeResponse) => {
      setVerifyError(null);
      setResult(null);
      if (!(await startCamera())) {
        throw captureError('Vui lòng cấp quyền camera trước khi xác thực.');
      }
      const total = current.requiredFrames || 6;
      setProgress(`Đang ghi nhận 0/${total} khung hình...`);
      const framesBase64 = await captureBurst(total, 340, (n) => setProgress(`Đang ghi nhận ${n}/${total} khung hình...`));
      if (framesBase64.length < MIN_FRAMES) {
        throw captureError('Không thể ghi nhận đủ khung hình từ camera. Vui lòng thử lại.');
      }
      setProgress('Đang đối chiếu khuôn mặt...');
      return faceApi.verifyFace({
        challengeId: current.challengeId,
        nonce: current.nonce,
        attemptId: current.attemptId,
        framesBase64,
      });
    },
    onSuccess: (res) => {
      setResult(res);
      onResult?.(res);
    },
    onError: (err) => setVerifyError(isAppUserError(err) ? err : extractUserError(err)),
    onSettled: () => {
      // The server accepts each challenge once, whatever the outcome.
      setProgress(null);
      setChallenge(null);
    },
  });

  const verify = useCallback(() => {
    if (challenge) mutate(challenge);
  }, [challenge, mutate]);

  return { challenge, challengeError, challengeLoading, requestChallenge, verify, verifying, verifyError, result, progress };
}
