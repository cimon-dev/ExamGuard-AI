import { useState, useEffect } from 'react';
import { Button } from './Button';
import { Dialog } from './Dialog';
import { FormField } from './FormField';
import { InlineAlert } from './InlineAlert';
import { Textarea } from './Textarea';

export interface ConfirmActionDialogProps {
  open: boolean;
  onClose: () => void;
  title: string;
  consequence: string;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: 'danger' | 'warning';
  requireReason?: boolean;
  reasonLabel?: string;
  reasonPlaceholder?: string;
  minReasonLength?: number;
  loading?: boolean;
  onConfirm: (reason: string) => void | Promise<void>;
}

export function ConfirmActionDialog({
  open,
  onClose,
  title,
  consequence,
  confirmLabel = 'Xác nhận',
  cancelLabel = 'Hủy',
  tone = 'danger',
  requireReason = true,
  reasonLabel = 'Lý do thực hiện',
  reasonPlaceholder = 'Nhập lý do ngắn gọn để lưu nhật ký kiểm toán...',
  minReasonLength = 5,
  loading = false,
  onConfirm,
}: ConfirmActionDialogProps) {
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState<string | undefined>(undefined);

  useEffect(() => {
    if (!open) {
      setReason('');
      setReasonError(undefined);
    }
  }, [open]);

  const handleSubmit = async () => {
    const trimmed = reason.trim();
    if (requireReason && trimmed.length < minReasonLength) {
      setReasonError(`Vui lòng nhập lý do tối thiểu ${minReasonLength} ký tự.`);
      return;
    }
    setReasonError(undefined);
    await onConfirm(trimmed);
  };

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={title}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={loading}>
            {cancelLabel}
          </Button>
          <Button
            variant={tone === 'danger' ? 'danger' : 'primary'}
            onClick={() => void handleSubmit()}
            loading={loading}
          >
            {confirmLabel}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-3">
        <InlineAlert tone={tone} message={consequence} />
        {requireReason && (
          <FormField label={reasonLabel} htmlFor="confirm-action-reason" required error={reasonError}>
            <Textarea
              id="confirm-action-reason"
              value={reason}
              onChange={(e) => {
                setReason(e.target.value);
                if (reasonError) setReasonError(undefined);
              }}
              placeholder={reasonPlaceholder}
              hasError={Boolean(reasonError)}
              rows={3}
            />
          </FormField>
        )}
      </div>
    </Dialog>
  );
}

