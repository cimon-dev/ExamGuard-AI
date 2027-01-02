import { forwardRef, type InputHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export type RadioProps = Omit<InputHTMLAttributes<HTMLInputElement>, 'type'>;

/** Nút chọn một đáp án. Giữ dạng tròn của trình duyệt để phân biệt với ô chọn nhiều. */
export const Radio = forwardRef<HTMLInputElement, RadioProps>(({ className, ...props }, ref) => (
  <input
    ref={ref}
    type="radio"
    className={cn('h-4 w-4 shrink-0 accent-primary cursor-pointer disabled:cursor-not-allowed', className)}
    {...props}
  />
));

Radio.displayName = 'Radio';
