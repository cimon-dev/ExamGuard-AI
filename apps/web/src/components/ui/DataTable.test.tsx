import type { ColumnDef } from '@tanstack/react-table';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { DataTable } from './DataTable';

interface Row {
  id: string;
  name: string;
}

const columns: ColumnDef<Row, unknown>[] = [
  { accessorKey: 'id', header: 'Mã' },
  { accessorKey: 'name', header: 'Tên' },
];

describe('DataTable', () => {
  it('renders loading, empty, error, and data + pagination states cleanly', () => {
    const { rerender } = render(<DataTable columns={columns} data={[]} loading={true} />);
    expect(screen.getByText('Đang tải dữ liệu...')).toBeInTheDocument();

    rerender(<DataTable columns={columns} data={[]} emptyMessage="Chưa có bản ghi." />);
    expect(screen.getByText('Chưa có bản ghi.')).toBeInTheDocument();

    const onRetry = vi.fn();
    rerender(<DataTable columns={columns} data={[]} errorMessage="Không tải được dữ liệu." onRetry={onRetry} />);
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
    expect(onRetry).toHaveBeenCalledTimes(1);

    const onPageChange = vi.fn();
    rerender(
      <DataTable
        columns={columns}
        data={[{ id: '1', name: 'Nguyễn Văn A' }]}
        pagination={{ page: 0, size: 10, totalItems: 25, totalPages: 3, onPageChange }}
      />,
    );
    expect(screen.getByText('Nguyễn Văn A')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Trang sau' }));
    expect(onPageChange).toHaveBeenCalledWith(1);
  });
});

