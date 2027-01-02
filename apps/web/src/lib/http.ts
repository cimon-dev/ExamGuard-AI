import axios, { type AxiosInstance, type InternalAxiosRequestConfig } from 'axios';
import { authTokenStore } from './auth-storage';
import { extractUserError } from './error-messages';

interface RetryableRequestConfig extends InternalAxiosRequestConfig {
  _retry?: boolean;
  skipAuthRefresh?: boolean;
}

type SessionExpiredListener = () => void;
const sessionExpiredListeners = new Set<SessionExpiredListener>();

export function onSessionExpired(listener: SessionExpiredListener): () => void {
  sessionExpiredListeners.add(listener);
  return () => {
    sessionExpiredListeners.delete(listener);
  };
}

function notifySessionExpired(): void {
  authTokenStore.clear();
  for (const listener of sessionExpiredListeners) {
    listener();
  }
}

export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 12)}`;
}

type RefreshOutcome =
  | { status: 'ok'; token: string }
  | { status: 'auth_failed' }
  | { status: 'transient_error' };

let refreshPromise: Promise<RefreshOutcome> | null = null;

async function refreshAccessToken(baseURL: string): Promise<RefreshOutcome> {
  const refreshToken = authTokenStore.getRefreshToken();
  if (!refreshToken) return { status: 'auth_failed' };

  try {
    const res = await axios.post<{ accessToken: string; refreshToken?: string }>(
      `${baseURL}/auth/refresh`,
      { refreshToken },
      { timeout: 10000 },
    );
    const nextAccess = res.data?.accessToken;
    if (!nextAccess) return { status: 'auth_failed' };
    authTokenStore.setTokens(nextAccess, res.data.refreshToken ?? refreshToken);
    return { status: 'ok', token: nextAccess };
  } catch (err) {
    // Only invalidate session when server explicitly rejects refresh token (401/403/423).
    // Transient network drops or 5xx MUST NOT log a student out mid-exam!
    if (axios.isAxiosError(err) && err.response) {
      const code = err.response.status;
      if (code === 401 || code === 403 || code === 423) {
        return { status: 'auth_failed' };
      }
    }
    return { status: 'transient_error' };
  }
}

export function createHttpClient(baseURL = '/api/v1'): AxiosInstance {
  const client = axios.create({
    baseURL,
    timeout: 15000,
    headers: {
      'Content-Type': 'application/json',
    },
  });

  client.interceptors.request.use((config) => {
    const token = authTokenStore.getAccessToken();
    if (token && !config.headers.Authorization) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    if (!config.headers['X-Trace-Id']) {
      config.headers['X-Trace-Id'] = createIdempotencyKey();
    }
    return config;
  });

  client.interceptors.response.use(
    (response) => response,
    async (error: unknown) => {
      if (axios.isAxiosError(error) && error.config) {
        const originalConfig = error.config as RetryableRequestConfig;
        // After the first password change the old token still says "change it": a fresh one settles that too.
        const needsFreshToken =
          error.response?.status === 401 ||
          (error.response?.data as { code?: string } | undefined)?.code === 'PASSWORD_CHANGE_REQUIRED';
        const isAuthEndpoint = originalConfig.url?.includes('/auth/login') || originalConfig.url?.includes('/auth/refresh');

        if (needsFreshToken && !originalConfig._retry && !originalConfig.skipAuthRefresh && !isAuthEndpoint) {
          originalConfig._retry = true;

          if (!refreshPromise) {
            refreshPromise = refreshAccessToken(baseURL).finally(() => {
              refreshPromise = null;
            });
          }

          const outcome = await refreshPromise;
          if (outcome.status === 'ok') {
            originalConfig.headers.Authorization = `Bearer ${outcome.token}`;
            return client(originalConfig);
          }

          if (outcome.status === 'auth_failed') {
            notifySessionExpired();
          }
        }
      }

      return Promise.reject(extractUserError(error));
    },
  );

  return client;
}

export const http = createHttpClient('/api/v1');

