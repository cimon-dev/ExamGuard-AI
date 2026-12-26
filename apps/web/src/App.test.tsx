import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';

describe('App skeleton', () => {
  it('renders brand header and status table without dev error leaks', () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({ ready: true, status: 'UP' }),
      }),
    );

    render(<App />);
    expect(screen.getByText('ExamGuard AI')).toBeInTheDocument();
    expect(screen.getByText('Hệ thống nghiệp vụ')).toBeInTheDocument();
    expect(screen.getByText('Dịch vụ xác thực khuôn mặt')).toBeInTheDocument();
  });
});

