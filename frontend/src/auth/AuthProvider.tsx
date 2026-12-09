import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, onSessionExpired, refreshSession, tokenStore } from '../lib/api';
import type { AuthResponse, User } from '../lib/types';

type Status = 'loading' | 'authenticated' | 'anonymous';

interface AuthContextValue {
  status: Status;
  user: User | null;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string, displayName: string) => Promise<void>;
  logout: () => Promise<void>;
  setUser: (u: User) => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading');
  const [user, setUser] = useState<User | null>(null);
  const queryClient = useQueryClient();

  const accept = useCallback((res: AuthResponse) => {
    tokenStore.set(res.accessToken);
    setUser(res.user);
    setStatus('authenticated');
  }, []);

  const clear = useCallback(() => {
    tokenStore.set(null);
    setUser(null);
    setStatus('anonymous');
    queryClient.clear();
  }, [queryClient]);

  // On page load, try to restore the session from the HttpOnly refresh cookie.
  useEffect(() => {
    let cancelled = false;
    refreshSession()
      .then((res) => !cancelled && accept(res))
      .catch(() => !cancelled && setStatus('anonymous'));
    return () => {
      cancelled = true;
    };
  }, [accept]);

  useEffect(() => {
    onSessionExpired(clear);
    return () => onSessionExpired(null);
  }, [clear]);

  const value = useMemo<AuthContextValue>(
    () => ({
      status,
      user,
      setUser,
      login: async (email, password) => {
        const res = await api.post<AuthResponse>('/auth/login', { email, password });
        accept(res.data);
      },
      register: async (email, password, displayName) => {
        const res = await api.post<AuthResponse>('/auth/register', { email, password, displayName });
        accept(res.data);
      },
      logout: async () => {
        try {
          await api.post('/auth/logout');
        } finally {
          clear();
        }
      },
    }),
    [status, user, accept, clear],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
