import { forwardRef, type SelectHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface SelectOption {
  value: string;
  label: string;
  disabled?: boolean;
}

export interface SelectProps extends SelectHTMLAttributes<HTMLSelectElement> {
  options?: SelectOption[];
  placeholderOption?: string;
  hasError?: boolean;
}

export const Select = forwardRef<HTMLSelectElement, SelectProps>(
  ({ className, options, placeholderOption, hasError, children, ...props }, ref) => {
    return (
      <select
        ref={ref}
        aria-invalid={hasError ? true : undefined}
        className={cn(
          'w-full h-[38px] px-3 bg-page text-ink text-[14px] border focus:outline-none focus:border-primary disabled:bg-subtle disabled:text-muted disabled:cursor-not-allowed',
          hasError ? 'border-status-danger' : 'border-line',
          className,
        )}
        {...props}
      >
        {placeholderOption && <option value="">{placeholderOption}</option>}
        {options
          ? options.map((opt) => (
              <option key={opt.value} value={opt.value} disabled={opt.disabled}>
                {opt.label}
              </option>
            ))
          : children}
      </select>
    );
  },
);

Select.displayName = 'Select';

