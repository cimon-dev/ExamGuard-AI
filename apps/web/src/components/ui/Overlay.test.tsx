import { useState } from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Dialog } from './Dialog';
import { Drawer } from './Drawer';

afterEach(cleanup);

describe('Drawer and Dialog keyboard behaviour', () => {
  it('lets Escape close only the topmost panel', () => {
    const closeDrawer = vi.fn();
    const closeDialog = vi.fn();
    render(
      <>
        <Drawer open onClose={closeDrawer} title="Chi tiết">
          <p>Nội dung</p>
        </Drawer>
        <Dialog open onClose={closeDialog} title="Xác nhận">
          <p>Hậu quả</p>
        </Dialog>
      </>,
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(closeDialog).toHaveBeenCalledTimes(1);
    expect(closeDrawer).not.toHaveBeenCalled();
  });

  it('moves focus into the panel, keeps it there when the page re-renders, and returns it on close', () => {
    function Page() {
      const [open, setOpen] = useState(false);
      const [tick, setTick] = useState(0);
      return (
        <>
          <button type="button" onClick={() => setOpen(true)}>
            Mở
          </button>
          <Dialog open={open} onClose={() => setOpen(false)} title="Nộp bài">
            <input aria-label="Lý do" />
            <button type="button" onClick={() => setTick((v) => v + 1)}>
              Nhịp {tick}
            </button>
          </Dialog>
        </>
      );
    }
    render(<Page />);
    const opener = screen.getByRole('button', { name: 'Mở' });
    opener.focus();
    fireEvent.click(opener);
    expect(screen.getByRole('dialog', { name: 'Nộp bài' })).toHaveFocus();

    const input = screen.getByLabelText('Lý do');
    input.focus();
    fireEvent.click(screen.getByRole('button', { name: 'Nhịp 0' }));
    expect(input).toHaveFocus();

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(opener).toHaveFocus();
  });
});
