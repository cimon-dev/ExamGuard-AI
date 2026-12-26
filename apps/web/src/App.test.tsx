import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { App } from './App';

describe('App routing', () => {
  it('redirects unauthenticated visitor to minimalist Vietnamese login screen', async () => {
    window.history.pushState({}, '', '/');
    render(<App />);
    expect(await screen.findByText('ExamGuard AI')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument();
  });
});
