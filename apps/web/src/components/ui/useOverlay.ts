import { useEffect, useRef, type RefObject } from 'react';

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/** Các lớp phủ đang mở, lớp trên cùng nằm cuối; chỉ lớp này nhận Esc và Tab. */
const openOverlays: symbol[] = [];

/**
 * Hành vi bàn phím chung cho Drawer và Dialog: đưa tiêu điểm vào khung khi mở, giữ Tab trong khung,
 * Esc để đóng, trả tiêu điểm về nút đã mở khi đóng.
 */
export function useOverlay<T extends HTMLElement>(open: boolean, onClose: () => void): RefObject<T | null> {
  const panelRef = useRef<T>(null);
  // Trang gọi thường truyền hàm mới ở mỗi lần vẽ (đồng hồ thi chạy từng giây), nên không đưa onClose vào deps.
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  });

  useEffect(() => {
    if (!open) return;
    const overlay = Symbol('overlay');
    openOverlays.push(overlay);

    const opener = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const panel = panelRef.current;
    if (panel && !panel.contains(document.activeElement)) {
      panel.focus({ preventScroll: true });
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (openOverlays[openOverlays.length - 1] !== overlay) return;
      if (event.key === 'Escape') {
        onCloseRef.current();
        return;
      }
      if (event.key !== 'Tab' || !panelRef.current) return;
      const focusable = Array.from(panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(
        (el) => el.getClientRects().length > 0,
      );
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (!first || !last) {
        event.preventDefault();
        return;
      }
      const current = document.activeElement;
      const outside = !panelRef.current.contains(current) || current === panelRef.current;
      if (event.shiftKey && (outside || current === first)) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && (outside || current === last)) {
        event.preventDefault();
        first.focus();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
      openOverlays.splice(openOverlays.indexOf(overlay), 1);
      if (opener?.isConnected) opener.focus({ preventScroll: true });
    };
  }, [open]);

  return panelRef;
}
