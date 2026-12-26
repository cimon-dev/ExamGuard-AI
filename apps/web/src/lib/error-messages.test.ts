import { AxiosError, AxiosHeaders } from 'axios';
import { describe, expect, it } from 'vitest';
import {
  ERROR_MESSAGE_MAP,
  extractUserError,
  getUserErrorMessage,
} from './error-messages';

const FORBIDDEN_DEV_LEAKS = [
  'AxiosError',
  'Internal Server Error',
  'Exception',
  'NullPointer',
  'SQL',
  'ERR_NETWORK',
  'JWT',
  'undefined',
  '500',
  '403',
];

describe('error-messages (NR-05 anti-dev-error guarantee)', () => {
  it('maps every registered errorCode to concise Vietnamese without dev jargon', () => {
    const keys = Object.keys(ERROR_MESSAGE_MAP);
    expect(keys.length).toBeGreaterThanOrEqual(27);

    for (const code of keys) {
      const msg = getUserErrorMessage(code);
      expect(msg.length).toBeGreaterThan(8);
      for (const bad of FORBIDDEN_DEV_LEAKS) {
        expect(msg).not.toContain(bad);
      }
    }
  });

  it('falls back safely when receiving raw Axios 500 or unknown JS Error', () => {
    const axios500 = new AxiosError(
      'Request failed with status code 500: NullPointerException at ExamService.java:42',
      'ERR_BAD_RESPONSE',
      undefined,
      undefined,
      {
        status: 500,
        statusText: 'Internal Server Error',
        headers: new AxiosHeaders(),
        config: { headers: new AxiosHeaders() },
        data: { code: 'UNKNOWN_NEW_BACKEND_CODE', traceId: 'tr-123' },
      },
    );

    const mapped = extractUserError(axios500);
    expect(mapped.code).toBe('UNKNOWN_NEW_BACKEND_CODE');
    expect(mapped.message).toBe(ERROR_MESSAGE_MAP.INTERNAL_ERROR);
    expect(mapped.traceId).toBe('tr-123');
    expect(mapped.message).not.toContain('NullPointer');
    expect(mapped.message).not.toContain('500');

    const rawJsError = extractUserError(new TypeError('Cannot read properties of undefined'));
    expect(rawJsError.code).toBe('INTERNAL_ERROR');
    expect(rawJsError.message).toBe(ERROR_MESSAGE_MAP.INTERNAL_ERROR);
  });

  it('maps network offline, timeout, 403, and validation field errors cleanly', () => {
    const networkErr = extractUserError(new AxiosError('Network Error', 'ERR_NETWORK'));
    expect(networkErr.code).toBe('NETWORK_OFFLINE');
    expect(networkErr.message).toContain('Mất kết nối mạng');

    const timeoutErr = extractUserError(new AxiosError('timeout of 15000ms exceeded', 'ECONNABORTED'));
    expect(timeoutErr.code).toBe('REQUEST_TIMEOUT');

    const validationErr = extractUserError(
      new AxiosError('Bad Request', 'ERR_BAD_REQUEST', undefined, undefined, {
        status: 400,
        statusText: 'Bad Request',
        headers: new AxiosHeaders(),
        config: { headers: new AxiosHeaders() },
        data: {
          code: 'VALIDATION_FAILED',
          fieldErrors: [{ field: 'minutes', code: 'VALUE_OUT_OF_RANGE' }],
        },
      }),
    );
    expect(validationErr.code).toBe('VALIDATION_FAILED');
    expect(validationErr.fieldErrors.minutes).toBe('Giá trị nằm ngoài phạm vi cho phép.');

    const nginx429 = extractUserError(
      new AxiosError('Too Many Requests', 'ERR_BAD_REQUEST', undefined, undefined, {
        status: 429,
        statusText: 'Too Many Requests',
        headers: new AxiosHeaders(),
        config: { headers: new AxiosHeaders() },
        data: '<html>429 Too Many Requests</html>',
      }),
    );
    expect(nginx429.code).toBe('RATE_LIMITED');

    const nginx413 = extractUserError(
      new AxiosError('Payload Too Large', 'ERR_BAD_REQUEST', undefined, undefined, {
        status: 413,
        statusText: 'Payload Too Large',
        headers: new AxiosHeaders(),
        config: { headers: new AxiosHeaders() },
        data: '<html>413 Request Entity Too Large</html>',
      }),
    );
    expect(nginx413.code).toBe('FILE_TOO_LARGE');
  });
});

