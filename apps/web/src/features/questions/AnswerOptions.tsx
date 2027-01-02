import { Check } from 'lucide-react';
import { cn } from '@/lib/cn';

export interface AnswerOption {
  id: string;
  text: string;
  correct: boolean;
}

/** Danh sách phương án có đánh dấu đáp án đúng. Chỉ dùng cho màn hình giảng viên, không dùng cho bản thí sinh xem. */
export function AnswerOptions({ options }: { options: AnswerOption[] }) {
  return (
    <ul className="space-y-1 text-[13px] text-ink">
      {options.map((option, index) => (
        <li key={option.id} className="relative flex items-start">
          <span className="w-5 shrink-0 text-muted">{String.fromCharCode(65 + index)}.</span>
          <span className={cn('min-w-0 break-words', option.correct && 'font-medium')}>{option.text}</span>
          {option.correct ? (
            <>
              <Check className="ml-2 mt-0.5 h-4 w-4 shrink-0 text-status-success" aria-hidden="true" />
              <span className="sr-only">Đáp án đúng</span>
            </>
          ) : null}
        </li>
      ))}
    </ul>
  );
}
