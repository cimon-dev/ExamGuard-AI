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
        'ui-control w-full h-[36px] px-3 bg-page text-ink text-[14px] border border-line-strong placeholder:text-muted transition-colors disabled:bg-subtle disabled:text-muted disabled:border-line disabled:cursor-not-allowed',
        className,
      )}
      {...props}
    />
  );
});

Input.displayName = 'Input';

