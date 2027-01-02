import { useEffect } from 'react';
import { Camera, RefreshCw, ShieldCheck } from 'lucide-react';
import { Button, Dialog, InlineAlert } from '@/components/ui';
import { getUserErrorMessage } from '@/lib/error-messages';
import { useFaceVerification } from './useFaceVerification';
import { useWebcam } from './useWebcam';

export interface ReverifyDialogProps {
  attemptId: string;
  reason: string | null;
  /** The server has closed the request: matched, or handed over to the proctor. */
  onSettled: () => void;
  onClose: () => void;
}

/** Mid-exam face check requested by the proctor. Mounted only while open so the camera is released after use. */
export function ReverifyDialog({ attemptId, reason, onSettled, onClose }: ReverifyDialogProps) {
  const webcam = useWebcam();
  const { videoRef, state: cameraState, errorMessage: cameraError, startCamera } = webcam;
  const { challenge, challengeError, challengeLoading, requestChallenge, verify, verifying, verifyError, result, progress } =
    useFaceVerification(webcam, (res) => {
      if (res.decision !== 'RETRY_REQUIRED' && res.decision !== 'NOT_VERIFIED') onSettled();
    });

  const noProfile = challengeError?.code === 'FACE_PROFILE_REQUIRED';
  const passed = result?.decision === 'VERIFIED';
  const handedOver = noProfile || result?.decision === 'MANUAL_REVIEW' || result?.decision === 'SERVICE_UNAVAILABLE';
  const finished = passed || handedOver;

  useEffect(() => {
    void startCamera();
  }, [startCamera]);

  // Asked for without a camera too: a student who has no reference face is handed to the proctor right away.
  const cameraSettled = cameraState === 'ready' || cameraState === 'error';
  useEffect(() => {
    if (cameraSettled && !challenge && !challengeLoading && !challengeError && !verifying && !finished) {
      requestChallenge(attemptId);
    }
  }, [attemptId, cameraSettled, challenge, challengeError, challengeLoading, finished, requestChallenge, verifying]);

  useEffect(() => {
    if (noProfile) onSettled();
  }, [noProfile, onSettled]);

  const primaryAction = finished ? (
    <Button variant="primary" onClick={onClose}>
      Tiếp tục làm bài
    </Button>
  ) : cameraState !== 'ready' ? (
    <Button variant="primary" loading={cameraState === 'starting'} onClick={() => void startCamera()}>
      <Camera className="h-4 w-4" aria-hidden="true" />
      <span>Bật camera</span>
    </Button>
  ) : challengeError ? (
    <Button variant="primary" loading={challengeLoading} onClick={() => requestChallenge(attemptId)}>
      <RefreshCw className="h-4 w-4" aria-hidden="true" />
      <span>Thử lại</span>
    </Button>
  ) : (
    <Button variant="primary" loading={verifying || challengeLoading} disabled={!challenge} onClick={verify}>
      <ShieldCheck className="h-4 w-4" aria-hidden="true" />
      <span>Bắt đầu xác thực</span>
    </Button>
  );

  return (
    <Dialog
      open
      onClose={onClose}
      title="Yêu cầu xác thực lại khuôn mặt"
      footer={
        <>
          {finished ? null : (
            <Button variant="secondary" disabled={verifying} onClick={onClose}>
              Để sau
            </Button>
          )}
          {primaryAction}
        </>
      }
    >
      <div className="space-y-3 text-[13px] text-ink" data-testid="reverify-dialog-body">
        {passed ? (
          <InlineAlert tone="success" message="Xác thực thành công. Bạn có thể tiếp tục làm bài." />
        ) : handedOver ? (
          <InlineAlert
            tone="warning"
            message={
              noProfile
                ? 'Bạn chưa có khuôn mặt mẫu để đối chiếu. Giám thị đã được báo để kiểm tra trực tiếp, bạn cứ tiếp tục làm bài.'
                : result?.decision === 'SERVICE_UNAVAILABLE'
                  ? 'Hệ thống xác thực đang gián đoạn. Giám thị đã được báo để kiểm tra trực tiếp, bạn cứ tiếp tục làm bài.'
                  : 'Khuôn mặt chưa khớp. Giám thị đã được báo để kiểm tra trực tiếp, bạn cứ tiếp tục làm bài.'
            }
          />
        ) : (
          <>
            <p>
              Giám thị cần xác nhận lại danh tính của bạn. Đồng hồ làm bài vẫn chạy.
              {reason ? <span className="mt-1 block text-muted">Lý do: {reason}</span> : null}
            </p>

            <div className="aspect-[4/3] w-full border border-line bg-subtle overflow-hidden flex items-center justify-center">
              <video
                ref={videoRef}
                playsInline
                muted
                className={`h-full w-full object-cover ${cameraState === 'ready' ? 'block' : 'hidden'}`}
              />
              {cameraState !== 'ready' ? (
                <div className="flex flex-col items-center gap-2 px-4 text-center text-muted">
                  <Camera className="h-5 w-5" aria-hidden="true" />
                  <span>{cameraState === 'starting' ? 'Đang khởi động camera...' : 'Camera chưa bật'}</span>
                </div>
              ) : null}
            </div>

            {challenge && cameraState === 'ready' ? (
              <p className="text-[18px] leading-7 font-semibold">{challenge.instruction}</p>
            ) : null}
            {progress ? (
              <p className="text-primary" role="status">
                {progress}
              </p>
            ) : null}

            {cameraError ? <InlineAlert tone="danger" message={cameraError} /> : null}
            {cameraState === 'error' ? (
              <p>Nếu máy không có camera, hãy báo giám thị để kiểm tra trực tiếp. Bạn vẫn có thể tiếp tục làm bài.</p>
            ) : null}
            {challengeError ? <InlineAlert tone="danger" message={challengeError.message} /> : null}
            {verifyError ? <InlineAlert tone="warning" message={verifyError.message} /> : null}
            {result ? (
              <InlineAlert
                tone="warning"
                message={`${getUserErrorMessage(result.reasonCode)} (Còn ${result.remainingRetries} lần thử)`}
              />
            ) : null}
          </>
        )}
      </div>
    </Dialog>
  );
}
