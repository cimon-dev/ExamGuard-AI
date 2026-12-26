import { useLayoutEffect, useRef, type ReactNode } from 'react';
import {
  flexRender,
  getCoreRowModel,
  useReactTable,
  type ColumnDef,
  type SortingState,
} from '@tanstack/react-table';
import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Search } from 'lucide-react';
import { cn } from '@/lib/cn';
import { Button } from './Button';
import { Input } from './Input';
import { EmptyState, ErrorState, LoadingState } from './StateBlocks';

export interface DataTablePagination {
  page: number; // 0-indexed
  size: number;
  totalItems: number;
  totalPages: number;
  onPageChange: (page: number) => void;
}

export interface DataTableProps<TData> {
  columns: ColumnDef<TData, unknown>[];
  data: TData[];
  getRowId?: (row: TData, index: number) => string;
  loading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  emptyMessage?: string;
  emptyAction?: ReactNode;
  searchValue?: string;
  onSearchChange?: (value: string) => void;
  searchPlaceholder?: string;
  filterSlot?: ReactNode;
  sorting?: SortingState;
  onSortingChange?: (sorting: SortingState) => void;
  pagination?: DataTablePagination;
  maxHeightClass?: string;
}

export function DataTable<TData>({
  columns,
  data,
  getRowId,
  loading = false,
  errorMessage = null,
  onRetry,
  emptyMessage = 'Không có dữ liệu phù hợp.',
  emptyAction,
  searchValue,
  onSearchChange,
  searchPlaceholder = 'Tìm kiếm...',
  filterSlot,
  sorting,
  onSortingChange,
  pagination,
  maxHeightClass,
}: DataTableProps<TData>) {
  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const savedScrollTopRef = useRef<number>(0);

  // Preserve scroll position when realtime updates refresh `data`
  useLayoutEffect(() => {
    const el = scrollContainerRef.current;
    if (el && savedScrollTopRef.current > 0) {
      el.scrollTop = savedScrollTopRef.current;
    }
  }, [data]);

  const table = useReactTable({
    data,
    columns,
    getRowId,
    state: {
      sorting: sorting ?? [],
    },
    manualSorting: Boolean(onSortingChange),
    onSortingChange: onSortingChange
      ? (updater) => {
          const next = typeof updater === 'function' ? updater(sorting ?? []) : updater;
          onSortingChange(next);
        }
      : undefined,
    getCoreRowModel: getCoreRowModel(),
  });

  const hasToolbar = Boolean(onSearchChange || filterSlot);

  return (
    <div className="flex flex-col gap-3">
      {hasToolbar && (
        <div className="flex flex-wrap items-center gap-2">
          {onSearchChange && (
            <div className="relative w-full sm:w-[280px]">
              <Search
                className="h-4 w-4 text-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none"
                aria-hidden="true"
              />
              <Input
                value={searchValue ?? ''}
                onChange={(e) => onSearchChange(e.target.value)}
                placeholder={searchPlaceholder}
                aria-label={searchPlaceholder}
                className="pl-9 h-[36px]"
              />
            </div>
          )}
          {filterSlot && <div className="flex flex-wrap items-center gap-2">{filterSlot}</div>}
        </div>
      )}

      {errorMessage ? (
        <ErrorState message={errorMessage} onRetry={onRetry} />
      ) : loading && data.length === 0 ? (
        <LoadingState />
      ) : data.length === 0 ? (
        <EmptyState message={emptyMessage} action={emptyAction} />
      ) : (
        <div className="border border-line bg-page">
          <div
            ref={scrollContainerRef}
            onScroll={(e) => {
              savedScrollTopRef.current = e.currentTarget.scrollTop;
            }}
            className={cn('overflow-x-auto', maxHeightClass && `overflow-y-auto ${maxHeightClass}`)}
          >
            <table className="w-full border-collapse text-[13px] text-ink">
              <thead className="bg-subtle border-b border-line sticky top-0 z-10">
                {table.getHeaderGroups().map((headerGroup) => (
                  <tr key={headerGroup.id}>
                    {headerGroup.headers.map((header) => {
                      const canSort = header.column.getCanSort() && Boolean(onSortingChange);
                      const sorted = header.column.getIsSorted();
                      return (
                        <th
                          key={header.id}
                          scope="col"
                          className="h-[40px] px-3 text-left font-medium text-ink whitespace-nowrap select-none"
                        >
                          {header.isPlaceholder ? null : canSort ? (
                            <button
                              type="button"
                              onClick={header.column.getToggleSortingHandler()}
                              className="inline-flex items-center gap-1.5 font-medium text-ink hover:text-primary cursor-pointer"
                            >
                              {flexRender(header.column.columnDef.header, header.getContext())}
                              {sorted === 'asc' ? (
                                <ArrowUp className="h-3.5 w-3.5 text-primary" aria-hidden="true" />
                              ) : sorted === 'desc' ? (
                                <ArrowDown className="h-3.5 w-3.5 text-primary" aria-hidden="true" />
                              ) : (
                                <ArrowUpDown className="h-3.5 w-3.5 text-muted" aria-hidden="true" />
                              )}
                            </button>
                          ) : (
                            flexRender(header.column.columnDef.header, header.getContext())
                          )}
                        </th>
                      );
                    })}
                  </tr>
                ))}
              </thead>
              <tbody>
                {table.getRowModel().rows.map((row) => (
                  <tr
                    key={row.id}
                    className="border-b border-line last:border-b-0 hover:bg-hover transition-colors"
                  >
                    {row.getVisibleCells().map((cell) => (
                      <td key={cell.id} className="h-[46px] px-3 align-middle">
                        {flexRender(cell.column.columnDef.cell, cell.getContext())}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {pagination && (
            <div className="h-[44px] px-3 border-t border-line bg-subtle flex items-center justify-between text-[13px] text-muted">
              <span className="tabular-nums">
                Tổng {pagination.totalItems} mục — Trang {pagination.page + 1}/{Math.max(1, pagination.totalPages)}
              </span>
              <div className="flex items-center gap-1.5">
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={pagination.page <= 0}
                  onClick={() => pagination.onPageChange(pagination.page - 1)}
                  aria-label="Trang trước"
                >
                  <ChevronLeft className="h-4 w-4" aria-hidden="true" />
                  <span>Trước</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={pagination.page + 1 >= pagination.totalPages}
                  onClick={() => pagination.onPageChange(pagination.page + 1)}
                  aria-label="Trang sau"
                >
                  <span>Sau</span>
                  <ChevronRight className="h-4 w-4" aria-hidden="true" />
                </Button>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

