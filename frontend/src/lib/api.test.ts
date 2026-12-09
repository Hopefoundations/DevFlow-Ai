import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import axios, { AxiosError, AxiosHeaders, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios';
import { api, errorMessage, qs, refreshSession, tokenStore } from './api';

const authResponse = (token: string) => ({ accessToken: token, tokenType: 'Bearer', expiresIn: 900, user: { id: '1', email: 'a@b.c', displayName: 'A', roles: [], createdAt: '' } });

describe('refreshSession', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    tokenStore.set(null);
  });

  it('shares one refresh call between concurrent callers (single flight)', async () => {
    const post = vi.spyOn(axios, 'post').mockImplementation(
      () => new Promise((resolve) => setTimeout(() => resolve({ data: authResponse('new-token') }), 10)),
    );
    const [a, b, c] = await Promise.all([refreshSession(), refreshSession(), refreshSession()]);
    expect(post).toHaveBeenCalledTimes(1);
    expect(a.accessToken).toBe('new-token');
    expect(b).toBe(a);
    expect(c).toBe(a);
    expect(tokenStore.get()).toBe('new-token');
  });
});

describe('api client 401 handling', () => {
  let calls: InternalAxiosRequestConfig[];
  const originalAdapter = api.defaults.adapter;

  beforeEach(() => {
    calls = [];
    tokenStore.set('expired');
  });
  afterEach(() => {
    api.defaults.adapter = originalAdapter;
    vi.restoreAllMocks();
    tokenStore.set(null);
  });

  it('refreshes once and retries the request with the new token', async () => {
    vi.spyOn(axios, 'post').mockResolvedValue({ data: authResponse('fresh') });
    const adapter: AxiosAdapter = async (config) => {
      calls.push(config);
      const auth = AxiosHeaders.from(config.headers).get('Authorization');
      if (auth === 'Bearer expired') {
        const response = { status: 401, statusText: 'Unauthorized', data: {}, headers: {}, config };
        throw new AxiosError('401', 'ERR_BAD_REQUEST', config, null, response);
      }
      return { status: 200, statusText: 'OK', data: { ok: true }, headers: {}, config };
    };
    api.defaults.adapter = adapter;

    const res = await api.get('/users/me');
    expect(res.data).toEqual({ ok: true });
    expect(calls).toHaveLength(2);
    expect(AxiosHeaders.from(calls[1].headers).get('Authorization')).toBe('Bearer fresh');
  });
});

describe('errorMessage', () => {
  const axiosError = (status: number, data: unknown) =>
    new AxiosError('x', 'ERR', undefined, null, { status, statusText: '', data, headers: {}, config: { headers: new AxiosHeaders() } });

  it('prefers field errors, then the server message', () => {
    expect(errorMessage(axiosError(400, { message: 'Validation failed', fieldErrors: { email: 'must be valid' } }))).toBe('email: must be valid');
    expect(errorMessage(axiosError(409, { message: 'Email already registered' }))).toBe('Email already registered');
  });

  it('explains network failures and falls back for unknown errors', () => {
    expect(errorMessage(new AxiosError('Network Error', 'ERR_NETWORK'))).toMatch(/Cannot reach/);
    expect(errorMessage(new Error('boom'), 'fallback')).toBe('fallback');
  });
});

describe('qs', () => {
  it('drops empty values', () => {
    expect(qs({ a: 1, b: '', c: undefined, d: 'x y', e: false })).toBe('?a=1&d=x+y&e=false');
    expect(qs({})).toBe('');
  });
});
