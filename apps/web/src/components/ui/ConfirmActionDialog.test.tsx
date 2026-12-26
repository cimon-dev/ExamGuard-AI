import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ConfirmActionDialog } from './ConfirmActionDialog';

describe('ConfirmActionDialog', () => {
  it('blocks confirmation when reason is missing or too short, then confirms with valid reason', () => {
    const onConfirm = vi.fn();
    const onClose = vi.fn();

    render(
      <ConfirmActionDialog
        open={true}
        onClose={onClose}
        title="Hủy lượt thi"
        consequence="Lượt thi sẽ chuyển sang trạng thái đã hủy."
        onConfirm={onConfirm}
      />,
    );

    expect(screen.getByText('Lượt thi sẽ chuyển sang trạng thái đã hủy.')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
    expect(onConfirm).not.toHaveBeenCalled();
    expect(screen.getByText('Vui lòng nhập lý do tối thiểu 5 ký tự.')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Lý do thực hiện/i), {
      target: { value: 'Thí sinh mất điện cần cấp lượt thi lại' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
    expect(onConfirm).toHaveBeenCalledWith('Thí sinh mất điện cần cấp lượt thi lại');
  });

  it('closes on Escape key press', () => {
    const onClose = vi.fn();
    render(
      <ConfirmActionDialog
        open={true}
        onClose={onClose}
        title="Xác nhận"
        consequence="Hậu quả thao tác."
        onConfirm={vi.fn()}
      />,
    );

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});

