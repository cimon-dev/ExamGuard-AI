import { forwardRef, type InputHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label?: string;
}

export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(({ className, label, id, ...props }, ref) => {
  const input = (
    <input
      ref={ref}
      id={id}
      type="checkbox"
      className={cn(
        'ui-check h-4 w-4 shrink-0 border border-line-strong bg-page hover:border-primary cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed',
        label && 'mt-0.5',
        className,
      )}
      {...props}
    />
  );

  if (!label) return input;

  return (
    <label htmlFor={id} className="inline-flex items-start gap-2 text-[14px] text-ink cursor-pointer select-none">
      {input}
      <span>{label}</span>
    </label>
  );
});

Checkbox.displayName = 'Checkbox';
