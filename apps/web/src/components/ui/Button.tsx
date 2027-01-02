import { forwardRef, type ButtonHTMLAttributes } from 'react';
import { Loader2 } from 'lucide-react';
import { cn } from '@/lib/cn';

export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'dangerOutline';
export type ButtonSize = 'row' | 'sm' | 'md';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  loading?: boolean;
}

const variantClasses: Record<ButtonVariant, string> = {
  primary:
    'font-medium bg-primary text-white border border-primary enabled:hover:bg-primary-hover enabled:hover:border-primary-hover',
  secondary: 'font-medium bg-page text-ink border border-line-strong enabled:hover:bg-hover enabled:active:bg-line',
  ghost: 'font-normal bg-transparent text-ink border border-transparent enabled:hover:bg-hover enabled:active:bg-line',
  danger: 'font-medium bg-status-danger text-white border border-status-danger enabled:hover:brightness-90',
  dangerOutline:
    'font-medium bg-page text-status-danger border border-line-strong enabled:hover:border-status-danger enabled:active:bg-hover',
};

const sizeClasses: Record<ButtonSize, string> = {
  row: 'h-[28px] px-2 text-[13px]',
  sm: 'h-[32px] px-3 text-[13px]',
  md: 'h-[36px] px-4 text-[14px]',
};

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(
  ({ className, variant = 'secondary', size = 'md', loading = false, disabled, children, type = 'button', ...props }, ref) => {
    const looksDisabled = Boolean(disabled) && !loading;
    return (
      <button
        ref={ref}
        type={type}
        disabled={disabled || loading}
        aria-busy={loading || undefined}
        className={cn(
          'inline-flex items-center justify-center gap-2 transition-colors cursor-pointer disabled:cursor-not-allowed select-none whitespace-nowrap',
          variantClasses[variant],
          sizeClasses[size],
          className,
          looksDisabled && (variant === 'ghost' ? 'text-muted' : 'bg-hover text-muted border-line'),
        )}
        {...props}
      >
        {loading && <Loader2 className="h-4 w-4 animate-spin shrink-0" aria-hidden="true" />}
        {children}
      </button>
    );
  },
);

Button.displayName = 'Button';
