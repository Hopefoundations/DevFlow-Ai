import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import type { ApiErrorBody, AuthResponse } from './types';

/**
 * HTTP client for the DevFlow backend.
 *
 * Security model (explained for beginners):
 * - The short-lived access token (15 min) lives only in memory, never in localStorage, so
 *   injected scripts can't read it from storage.
 * - The long-lived refresh token is an HttpOnly cookie the browser sends automatically to
 *   /api/auth; JavaScript can't read it at all.
 * - When a request fails with 401 we refresh once and retry. Concurrent 401s share one
 *   refresh call ("single flight"), because the backend rotates refresh tokens and treats
 *   reuse of an old one as theft.
 */
let accessToken: string | null = null;
let refreshPromise: Promise<AuthResponse> | null = null;
let sessionExpiredHandler: (() => void) | null = null;

export const tokenStore = {
  get: () => accessToken,
  set: (token: string | null) => {
    accessToken = token;
  },
};

export function onSessionExpired(handler: (() => void) | null) {
  sessionExpiredHandler = handler;
}

export const api = axios.create({ baseURL: '/api', withCredentials: true, timeout: 150_000 });

api.interceptors.request.use((config) => {
  if (accessToken) {
    config.headers.set('Authorization', `Bearer ${accessToken}`);
  }
  return config;
});

export function refreshSession(): Promise<AuthResponse> {
  if (!refreshPromise) {
    refreshPromise = axios
      .post<AuthResponse>('/api/auth/refresh', null, { withCredentials: true })
      .then((res) => {
        accessToken = res.data.accessToken;
        return res.data;
      })
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

type RetriableConfig = InternalAxiosRequestConfig & { _retried?: boolean };

api.interceptors.response.use(
  (res) => res,
  async (error: AxiosError) => {
    const original = error.config as RetriableConfig | undefined;
    const isAuthCall = (original?.url ?? '').startsWith('/auth/');
    if (error.response?.status === 401 && original && !original._retried && !isAuthCall) {
      original._retried = true;
      try {
        await refreshSession();
        return api(original);
      } catch {
        accessToken = null;
        sessionExpiredHandler?.();
      }
    }
    return Promise.reject(error);
  },
);

/** A user-friendly message for any error thrown by the API client. */
export function errorMessage(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as Partial<ApiErrorBody> | undefined;
    if (data?.fieldErrors && Object.keys(data.fieldErrors).length > 0) {
      const [field, msg] = Object.entries(data.fieldErrors)[0];
      return `${field}: ${msg}`;
    }
    if (data?.message) return data.message;
    if (error.code === 'ECONNABORTED') return 'The request timed out.';
    if (!error.response) return 'Cannot reach the DevFlow server. Is the backend running?';
    if (error.response.status === 403) return 'You do not have permission to do that.';
    if (error.response.status === 404) return 'Not found.';
  }
  return fallback;
}

export function errorCode(error: unknown): string | undefined {
  if (axios.isAxiosError(error)) {
    return (error.response?.data as Partial<ApiErrorBody> | undefined)?.code;
  }
  return undefined;
}

/** Build a query string, dropping empty values. */
export function qs(params: Record<string, string | number | boolean | undefined | null>): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : '';
}
