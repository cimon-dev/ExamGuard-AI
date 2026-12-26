import { forwardRef, type TextareaHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface TextareaProps extends TextareaHTMLAttributes<HTMLTextAreaElement> {
  hasError?: boolean;
}

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaProps>(({ className, hasError, ...props }, ref) => {
  return (
    <textarea
      ref={ref}
      aria-invalid={hasError ? true : undefined}
      className={cn(
        'w-full min-h-[84px] px-3 py-2 bg-page text-ink text-[14px] border placeholder:text-muted focus:outline-none focus:border-primary disabled:bg-subtle disabled:text-muted disabled:cursor-not-allowed resize-y',
        hasError ? 'border-status-danger' : 'border-line',
        className,
      )}
      {...props}
    />
  );
});

Textarea.displayName = 'Textarea';

