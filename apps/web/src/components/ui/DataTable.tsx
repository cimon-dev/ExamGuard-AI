import { useEffect, useLayoutEffect, useRef, type ReactNode } from 'react';
import {
  flexRender,
  getCoreRowModel,
  useReactTable,
  type Column,
  type ColumnDef,
  type RowData,
  type SortingState,
} from '@tanstack/react-table';
import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Search } from 'lucide-react';
import { cn } from '@/lib/cn';
import { Input } from './Input';
import { EmptyState, ErrorState, LoadingState } from './StateBlocks';

declare module '@tanstack/react-table' {
  // eslint-disable-next-line @typescript-eslint/no-unused-vars
  interface ColumnMeta<TData extends RowData, TValue> {
    /** Cột số và cột thao tác canh phải. */
    align?: 'right';
    className?: string;
  }
}

const pageButtonClass =
  'inline-flex h-8 w-8 items-center justify-center border border-transparent text-ink enabled:hover:bg-hover disabled:text-line-strong disabled:cursor-not-allowed cursor-pointer transition-colors';

const ACTION_COLUMN_IDS = new Set(['actions', 'detail']);

function columnClass<TData>(column: Column<TData, unknown>): string {
  const isAction = ACTION_COLUMN_IDS.has(column.id);
  return cn(
    isAction && 'w-px whitespace-nowrap',
    (isAction || column.columnDef.meta?.align === 'right') && 'text-right',
    column.columnDef.meta?.className,
  );
}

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
  /** Đang tải trang hoặc bộ lọc mới trong khi vẫn hiện dữ liệu cũ. */
  fetching?: boolean;
  /** Có yêu cầu tải lại đang chạy; số trang trong bộ nhớ tạm khi đó có thể đã cũ. */
  refreshing?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  emptyMessage?: string;
  emptyAction?: ReactNode;
  searchValue?: string;
  onSearchChange?: (value: string) => void;
  searchPlaceholder?: string;
  /** Tên đọc cho trình đọc màn hình khi gợi ý trong ô dài hơn tên. */
  searchLabel?: string;
  filterSlot?: ReactNode;
  sorting?: SortingState;
  onSortingChange?: (sorting: SortingState) => void;
  pagination?: DataTablePagination;
  maxHeightClass?: string;
  /** Bề rộng tối thiểu của bảng; bảng cuộn ngang trong khung thay vì làm tràn trang. */
  minWidthClass?: string;
}

export function DataTable<TData>({
  columns,
  data,
  getRowId,
  loading = false,
  fetching = false,
  refreshing = fetching,
  errorMessage = null,
  onRetry,
  emptyMessage = 'Không có dữ liệu phù hợp.',
  emptyAction,
  searchValue,
  onSearchChange,
  searchPlaceholder = 'Tìm kiếm...',
  searchLabel = searchPlaceholder,
  filterSlot,
  sorting,
  onSortingChange,
  pagination,
  maxHeightClass,
  minWidthClass = 'max-lg:min-w-[720px]',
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

  // The last page can empty itself, for example after archiving its only row.
  const lastPage = pagination && pagination.totalPages > 0 ? pagination.totalPages - 1 : null;
  const pastTheEnd = !loading && !refreshing && !errorMessage && lastPage !== null && pagination !== undefined && pagination.page > lastPage;
  const onPageChange = pagination?.onPageChange;
  useEffect(() => {
    if (pastTheEnd && lastPage !== null) onPageChange?.(lastPage);
  }, [pastTheEnd, lastPage, onPageChange]);

  const placeholder = errorMessage ? (
    <ErrorState bare message={errorMessage} onRetry={onRetry} />
  ) : data.length > 0 ? null : loading || fetching ? (
    <LoadingState bare />
  ) : (
    <EmptyState bare message={emptyMessage} action={emptyAction} />
  );

  const hasToolbar = Boolean(onSearchChange || filterSlot);

  return (
    <div className="flex flex-col gap-3">
      {hasToolbar && (
        <div className="flex flex-wrap items-center gap-2">
          {onSearchChange && (
            <div className="relative w-full sm:w-[240px]">
              <Search
                className="h-4 w-4 text-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none"
                aria-hidden="true"
              />
              <Input
                value={searchValue ?? ''}
                onChange={(e) => onSearchChange(e.target.value)}
                placeholder={searchPlaceholder}
                aria-label={searchLabel}
                className="pl-9"
              />
            </div>
          )}
          {filterSlot && <div className="flex flex-wrap items-center gap-2">{filterSlot}</div>}
        </div>
      )}

      <div className="border border-line bg-page">
        <div
          ref={scrollContainerRef}
          onScroll={(e) => {
            savedScrollTopRef.current = e.currentTarget.scrollTop;
          }}
          className={cn('relative overflow-x-auto', maxHeightClass && `overflow-y-auto ${maxHeightClass}`)}
        >
          <table className={cn('w-full border-collapse text-[13px] text-ink tabular-nums', minWidthClass)}>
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
                        aria-sort={
                          sorted === 'asc' ? 'ascending' : sorted === 'desc' ? 'descending' : canSort ? 'none' : undefined
                        }
                        className={cn(
                          'h-[40px] px-3 text-left text-[12px] font-medium text-muted whitespace-nowrap select-none',
                          columnClass(header.column),
                        )}
                      >
                        {header.isPlaceholder ? null : canSort ? (
                          <button
                            type="button"
                            onClick={header.column.getToggleSortingHandler()}
                            className={cn(
                              'inline-flex items-center gap-1 font-medium hover:text-ink cursor-pointer transition-colors',
                              sorted && 'text-ink',
                            )}
                          >
                            {flexRender(header.column.columnDef.header, header.getContext())}
                            {sorted === 'asc' ? (
                              <ArrowUp className="h-4 w-4 text-primary" aria-hidden="true" />
                            ) : sorted === 'desc' ? (
                              <ArrowDown className="h-4 w-4 text-primary" aria-hidden="true" />
                            ) : (
                              <ArrowUpDown className="h-4 w-4 text-line-strong" aria-hidden="true" />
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
            <tbody aria-busy={fetching || undefined} className={cn('transition-opacity', fetching && 'opacity-60')}>
              {placeholder ? (
                <tr>
                  <td colSpan={table.getVisibleLeafColumns().length} className="h-[184px] align-middle">
                    {placeholder}
                  </td>
                </tr>
              ) : (
                table.getRowModel().rows.map((row) => (
                  <tr
                    key={row.id}
                    className="border-b border-line last:border-b-0 hover:bg-subtle transition-colors"
                  >
                    {row.getVisibleCells().map((cell) => (
                      <td key={cell.id} className={cn('h-[46px] px-3 align-middle', columnClass(cell.column))}>
                        {flexRender(cell.column.columnDef.cell, cell.getContext())}
                      </td>
                    ))}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        {pagination && !placeholder && (
          <div className="h-[44px] px-3 border-t border-line flex items-center justify-between text-[13px] text-muted">
            <span className="tabular-nums">Tổng {pagination.totalItems} mục</span>
            {pagination.totalPages > 1 && (
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  aria-label="Trang trước"
                  disabled={pagination.page <= 0}
                  onClick={() => pagination.onPageChange(pagination.page - 1)}
                  className={pageButtonClass}
                >
                  <ChevronLeft className="h-4 w-4" aria-hidden="true" />
                </button>
                <span className="px-2 tabular-nums">
                  Trang {pagination.page + 1}/{pagination.totalPages}
                </span>
                <button
                  type="button"
                  aria-label="Trang sau"
                  disabled={pagination.page + 1 >= pagination.totalPages}
                  onClick={() => pagination.onPageChange(pagination.page + 1)}
                  className={pageButtonClass}
                >
                  <ChevronRight className="h-4 w-4" aria-hidden="true" />
                </button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
