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

let refreshPromise: Promise<string | null> | null = null;

async function refreshAccessToken(baseURL: string): Promise<string | null> {
  const refreshToken = authTokenStore.getRefreshToken();
  if (!refreshToken) return null;

  try {
    const res = await axios.post<{ accessToken: string; refreshToken?: string }>(
      `${baseURL}/auth/refresh`,
      { refreshToken },
      { timeout: 10000 },
    );
    const nextAccess = res.data?.accessToken;
    if (!nextAccess) return null;
    authTokenStore.setTokens(nextAccess, res.data.refreshToken ?? refreshToken);
    return nextAccess;
  } catch {
    return null;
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
        const isUnauthorized = error.response?.status === 401;
        const isAuthEndpoint = originalConfig.url?.includes('/auth/login') || originalConfig.url?.includes('/auth/refresh');

        if (isUnauthorized && !originalConfig._retry && !originalConfig.skipAuthRefresh && !isAuthEndpoint) {
          originalConfig._retry = true;

          if (!refreshPromise) {
            refreshPromise = refreshAccessToken(baseURL).finally(() => {
              refreshPromise = null;
            });
          }

          const newToken = await refreshPromise;
          if (newToken) {
            originalConfig.headers.Authorization = `Bearer ${newToken}`;
            return client(originalConfig);
          }

          notifySessionExpired();
        }
      }

      return Promise.reject(extractUserError(error));
    },
  );

  return client;
}

export const http = createHttpClient('/api/v1');

