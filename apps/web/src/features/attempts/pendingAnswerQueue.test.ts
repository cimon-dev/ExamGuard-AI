import { beforeEach, describe, expect, it } from 'vitest';
import { pendingAnswerQueue, type PendingAnswerOp } from './attempts.api';

function op(question: string, option: string, sequence: number, expected?: number): PendingAnswerOp {
  return {
    examVersionQuestionId: question,
    selectedOptionIds: [option],
    idempotencyKey: `${question}-${option}`,
    clientSequence: sequence,
    expectedAnswerVersion: expected,
  };
}

describe('pendingAnswerQueue', () => {
  beforeEach(() => localStorage.clear());

  it('keeps the version check when nothing for the question is waiting', () => {
    expect(pendingAnswerQueue.enqueue('a1', op('q1', 'B', 1, 1))[0]?.expectedAnswerVersion).toBe(1);
  });

  it('drops the version check when an unconfirmed choice is replaced, so the newest choice is never rejected', () => {
    pendingAnswerQueue.enqueue('a1', op('q1', 'B', 1, 1));
    pendingAnswerQueue.enqueue('a1', op('q2', 'A', 2, 4));
    const queue = pendingAnswerQueue.enqueue('a1', op('q1', 'C', 3, 1));

    expect(queue.map((item) => item.idempotencyKey)).toEqual(['q2-A', 'q1-C']);
    expect(queue[0]?.expectedAnswerVersion).toBe(4);
    expect(queue[1]?.expectedAnswerVersion).toBeUndefined();
  });

  it('keeps a choice made while an older one for the same question was being sent', () => {
    pendingAnswerQueue.enqueue('a1', op('q1', 'B', 1, 1));
    pendingAnswerQueue.enqueue('a1', op('q1', 'C', 2, 1));
    expect(pendingAnswerQueue.removeKeys('a1', new Set(['q1-B'])).map((item) => item.idempotencyKey)).toEqual(['q1-C']);
  });
});
