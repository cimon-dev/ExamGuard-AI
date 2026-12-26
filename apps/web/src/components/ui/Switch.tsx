import { cn } from '@/lib/cn';

export interface SwitchProps {
  id?: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
  label?: string;
  disabled?: boolean;
}

export function Switch({ id, checked, onChange, label, disabled = false }: SwitchProps) {
  return (
    <div className="inline-flex items-center gap-2.5">
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        disabled={disabled}
        onClick={() => onChange(!checked)}
        className={cn(
          'relative inline-flex h-[22px] w-[40px] shrink-0 items-center border transition-colors cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed',
          checked ? 'bg-primary border-primary' : 'bg-subtle border-line-strong',
        )}
      >
        <span
          className={cn(
            'inline-block h-[16px] w-[16px] bg-page border border-line-strong transition-transform',
            checked ? 'translate-x-[20px] border-page' : 'translate-x-[2px]',
          )}
        />
      </button>
      {label && (
        <label htmlFor={id} className="text-[14px] text-ink cursor-pointer select-none">
          {label}
        </label>
      )}
    </div>
  );
}

