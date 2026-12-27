import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Camera, RefreshCw, ShieldCheck, Trash2 } from 'lucide-react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  ErrorState,
  InlineAlert,
  LoadingState,
  StatusTag,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { faceApi, type FaceProfileStatus } from './face.api';
import { useWebcam } from './useWebcam';

const PROFILE_STATUS_META: Record<FaceProfileStatus, { label: string; tone: 'neutral' | 'success' | 'warning' | 'danger' }> = {
  NOT_ENROLLED: { label: 'Chưa đăng ký', tone: 'neutral' },
  ACTIVE: { label: 'Đã đăng ký', tone: 'success' },
  REVOKED: { label: 'Đã thu hồi', tone: 'warning' },
  PURGED: { label: 'Đã xóa dữ liệu', tone: 'neutral' },
};

export function FaceProfilePage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const returnTo = searchParams.get('returnTo');
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const { videoRef, state: cameraState, errorMessage: cameraError, startCamera, stopCamera, captureFrame } = useWebcam();

  const [consentChecked, setConsentChecked] = useState(false);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);
  const [purgeOpen, setPurgeOpen] = useState(false);

  const profileQuery = useQuery({
    queryKey: ['face-profile-me'],
    queryFn: () => faceApi.getMyProfile(),
  });

  const enrollMutation = useMutation({
    mutationFn: async () => {
      setFeedbackError(null);
      if (!consentChecked) {
        throw new Error('Bạn cần đánh dấu đồng ý sử dụng dữ liệu khuôn mặt trước khi tiếp tục.');
      }
      const frame = captureFrame(640, 0.85);
      if (!frame) {
        throw new Error('Vui lòng bật camera và chờ hình ảnh hiển thị rõ trước khi chụp.');
      }
      return faceApi.enrollMyFace({
        consentAccepted: true,
        imageBase64: frame,
        updateReason: profileQuery.data?.enrolled ? 'Thí sinh cập nhật khuôn mặt mẫu' : undefined,
      });
    },
    onSuccess: () => {
      notify('Đã đăng ký khuôn mặt mẫu thành công.', 'success');
      setFeedbackError(null);
      stopCamera();
      void queryClient.invalidateQueries({ queryKey: ['face-profile-me'] });
    },
    onError: (err) => {
      const msg = err instanceof Error && !('isAxiosError' in err) ? err.message : extractUserError(err).message;
      setFeedbackError(msg);
    },
  });

  const purgeMutation = useMutation({
    mutationFn: (reason: string) => faceApi.purgeMyProfile(reason),
    onSuccess: () => {
      notify('Đã thu hồi và xóa toàn bộ dữ liệu sinh trắc khuôn mặt.', 'info');
      setPurgeOpen(false);
      setConsentChecked(false);
      void queryClient.invalidateQueries({ queryKey: ['face-profile-me'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const profile = profileQuery.data;

  return (
    <RoleShell
      pageTitle="Khuôn mặt mẫu"
      pageActions={
        returnTo ? (
          <Button variant="secondary" size="sm" onClick={() => navigate(returnTo)}>
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại check-in</span>
          </Button>
        ) : undefined
      }
    >
      {profileQuery.isLoading ? (
        <LoadingState message="Đang tải trạng thái hồ sơ khuôn mặt..." />
      ) : profileQuery.error ? (
        <ErrorState
          message={extractUserError(profileQuery.error).message}
          onRetry={() => void profileQuery.refetch()}
        />
      ) : (
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-12">
          {/* Block 1: Camera Capture */}
          <section className="lg:col-span-7 border border-line bg-page p-5 space-y-4">
            <div className="flex items-center justify-between border-b border-line pb-3">
              <h2 className="text-[15px] font-semibold text-ink">Chụp ảnh khuôn mặt chính diện</h2>
              <span className="text-[12px] text-muted">1 người, đủ sáng, nhìn thẳng</span>
            </div>

            {cameraError ? <InlineAlert tone="danger" message={cameraError} /> : null}
            {feedbackError ? <InlineAlert tone="warning" message={feedbackError} /> : null}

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
                  <span>{cameraState === 'starting' ? 'Đang khởi động camera...' : 'Camera đang tắt'}</span>
                </div>
              ) : null}
            </div>

            <div className="flex flex-wrap items-center gap-2 pt-1">
              {cameraState !== 'ready' ? (
                <Button variant="secondary" onClick={() => void startCamera()} loading={cameraState === 'starting'}>
                  <Camera className="h-4 w-4" aria-hidden="true" />
                  <span>Bật camera</span>
                </Button>
              ) : (
                <Button variant="ghost" onClick={stopCamera}>
                  Tắt camera
                </Button>
              )}

              <Button
                variant="primary"
                disabled={cameraState !== 'ready' || !consentChecked}
                loading={enrollMutation.isPending}
                onClick={() => enrollMutation.mutate()}
              >
                {profile?.enrolled ? (
                  <>
                    <RefreshCw className="h-4 w-4" aria-hidden="true" />
                    <span>Cập nhật khuôn mặt</span>
                  </>
                ) : (
                  <>
                    <ShieldCheck className="h-4 w-4" aria-hidden="true" />
                    <span>Chụp & Đăng ký khuôn mặt</span>
                  </>
                )}
              </Button>

              {returnTo && profile?.enrolled ? (
                <Button variant="secondary" onClick={() => navigate(returnTo)}>
                  Tiếp tục check-in
                </Button>
              ) : null}
            </div>
          </section>

          {/* Block 2: Profile Status & Privacy Consent (Luật BVDLCN 2025) */}
          <section className="lg:col-span-5 border border-line bg-page p-5 flex flex-col justify-between gap-5">
            <div className="space-y-4">
              <div className="flex items-center justify-between border-b border-line pb-3">
                <h2 className="text-[15px] font-semibold text-ink">Trạng thái & Quyền riêng tư</h2>
                {profile ? (
                  <StatusTag
                    tone={PROFILE_STATUS_META[profile.status].tone}
                    label={PROFILE_STATUS_META[profile.status].label}
                  />
                ) : null}
              </div>

              <dl className="grid grid-cols-[140px_1fr] gap-y-2 text-[13px]">
                <dt className="text-muted">Mô hình AI</dt>
                <dd className="font-mono text-ink">{profile?.modelName ?? '—'}</dd>
                <dt className="text-muted">Phiên bản mẫu</dt>
                <dd className="tabular-nums text-ink">{profile?.versionCount ?? 0}</dd>
                <dt className="text-muted">Hạn lưu trữ</dt>
                <dd className="tabular-nums text-ink">
                  {profile?.retentionExpiresAt ? new Date(profile.retentionExpiresAt).toLocaleDateString('vi-VN') : '—'}
                </dd>
                <dt className="text-muted">Cập nhật gần nhất</dt>
                <dd className="tabular-nums text-ink">
                  {profile?.updatedAt ? new Date(profile.updatedAt).toLocaleString('vi-VN') : '—'}
                </dd>
              </dl>

              <div className="border-t border-line pt-4 space-y-2 text-[13px] text-ink">
                <div className="font-medium">Tóm tắt bảo vệ dữ liệu sinh trắc học</div>
                <ul className="list-disc pl-5 space-y-1 text-muted text-[12px]">
                  <li>Chỉ dùng cho mục đích xác thực danh tính thí sinh trong các ca thi được phân công.</li>
                  <li>Không lưu ảnh khuôn mặt thô dài hạn; chỉ lưu đặc trưng số hóa đã mã hóa AES-256-GCM.</li>
                  <li>Dữ liệu tự động xóa khi hết hạn lưu trữ hoặc ngay khi bạn yêu cầu thu hồi.</li>
                </ul>

                <label className="flex items-start gap-2.5 pt-2 cursor-pointer">
                  <Checkbox
                    checked={consentChecked}
                    onChange={(e) => {
                      setConsentChecked(e.target.checked);
                      if (feedbackError) setFeedbackError(null);
                    }}
                  />
                  <span className="text-[13px] text-ink">
                    Tôi đồng ý cho phép hệ thống trích xuất và mã hóa đặc trưng khuôn mặt phục vụ xác thực thi cử.
                  </span>
                </label>
              </div>
            </div>

            {profile && profile.status === 'ACTIVE' ? (
              <div className="border-t border-line pt-4">
                <Button variant="ghost" size="sm" onClick={() => setPurgeOpen(true)}>
                  <Trash2 className="h-3.5 w-3.5 text-status-danger" aria-hidden="true" />
                  <span className="text-status-danger">Thu hồi & Xóa dữ liệu sinh trắc</span>
                </Button>
              </div>
            ) : null}
          </section>
        </div>
      )}

      <ConfirmActionDialog
        open={purgeOpen}
        onClose={() => setPurgeOpen(false)}
        title="Thu hồi và xóa dữ liệu khuôn mặt"
        consequence="Toàn bộ đặc trưng khuôn mặt đã mã hóa sẽ bị xóa khỏi hệ thống. Bạn sẽ cần đăng ký lại trước khi tham gia ca thi yêu cầu xác thực khuôn mặt."
        confirmLabel="Xác nhận xóa"
        tone="danger"
        loading={purgeMutation.isPending}
        onConfirm={(reason) => purgeMutation.mutate(reason)}
      />
    </RoleShell>
  );
}
