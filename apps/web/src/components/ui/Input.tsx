import { forwardRef, type InputHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  hasError?: boolean;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(({ className, hasError, ...props }, ref) => {
  return (
    <input
      ref={ref}
      aria-invalid={hasError ? true : undefined}
      className={cn(
        'w-full h-[38px] px-3 bg-page text-ink text-[14px] border placeholder:text-muted focus:outline-none focus:border-primary disabled:bg-subtle disabled:text-muted disabled:cursor-not-allowed',
        hasError ? 'border-status-danger' : 'border-line',
        className,
      )}
      {...props}
    />
  );
});

Input.displayName = 'Input';

