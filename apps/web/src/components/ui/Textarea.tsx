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
        'ui-control w-full min-h-[84px] px-3 py-2 bg-page text-ink text-[14px] border border-line-strong placeholder:text-muted transition-colors disabled:bg-subtle disabled:text-muted disabled:border-line disabled:cursor-not-allowed resize-y',
        className,
      )}
      {...props}
    />
  );
});

Textarea.displayName = 'Textarea';

