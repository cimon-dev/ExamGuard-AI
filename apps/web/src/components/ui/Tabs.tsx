import { cn } from '@/lib/cn';

export interface TabItem {
  id: string;
  label: string;
  count?: number;
}

export interface TabsProps {
  items: TabItem[];
  activeId: string;
  onChange: (id: string) => void;
  className?: string;
}

export function Tabs({ items, activeId, onChange, className }: TabsProps) {
  return (
    <div role="tablist" className={cn('flex items-center border-b border-line gap-1 overflow-x-auto', className)}>
      {items.map((tab) => {
        const isActive = tab.id === activeId;
        return (
          <button
            key={tab.id}
            role="tab"
            type="button"
            aria-selected={isActive}
            onClick={() => onChange(tab.id)}
            className={cn(
              'focus-inset h-[40px] px-3 text-[14px] border-b-2 whitespace-nowrap cursor-pointer transition-colors',
              isActive
                ? 'border-primary text-primary font-medium'
                : 'border-transparent text-muted hover:text-ink',
            )}
          >
            <span>{tab.label}</span>
            {typeof tab.count === 'number' && (
              <span className="ml-2 text-[12px] font-normal text-muted tabular-nums">{tab.count}</span>
            )}
          </button>
        );
      })}
    </div>
  );
}

