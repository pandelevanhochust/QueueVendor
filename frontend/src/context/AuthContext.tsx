'use client';

import { usePathname } from 'next/navigation';
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, translateApiError } from '@/lib/api';
import type { AuthAccount, StudioSummary } from '@/lib/types';

export interface AuthActionResult {
  ok: boolean;
  error?: string;
  account?: AuthAccount;
  studio?: StudioSummary;
}

export interface SignUpPayload {
  studioName: string;
  ownerName: string;
  email: string;
  password: string;
}

interface AuthValue {
  /** Initial /api/auth/me check completed. */
  ready: boolean;
  account: AuthAccount | null;
  studio: StudioSummary | null;
  isAuthed: boolean;
  isAdmin: boolean;
  isOwnerAdmin: boolean;
  isStaff: boolean;
  isPlatformAdmin: boolean;
  /** True after a previously authenticated session receives a 401 from the server. */
  expired: boolean;
  markExpired: () => void;
  login: (loginId: string, password: string) => Promise<AuthActionResult>;
  signUp: (payload: SignUpPayload) => Promise<AuthActionResult>;
  logout: () => Promise<void>;
  deleteStudio: () => Promise<string | null>;
  changePassword: (currentPassword: string, newPassword: string) => Promise<string | null>;
  refresh: () => Promise<void>;
}

const Ctx = createContext<AuthValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  // Public pages: a guest has no staff login, so do not look one up.
  const isGuestRoute = /^\/(guest|book|explore)(\/|$)/.test(pathname ?? '');

  const [ready, setReady] = useState(isGuestRoute);
  const [account, setAccount] = useState<AuthAccount | null>(null);
  const [studio, setStudio] = useState<StudioSummary | null>(null);
  const [expired, setExpired] = useState(false);

  const refresh = useCallback(async () => {
    try {
      const r = await api('/api/auth/me');
      if (r.ok && r.data?.authenticated && r.data.account) {
        setAccount(r.data.account);
        setStudio(r.data.studio ?? null);
      } else {
        setAccount(null);
        setStudio(null);
      }
    } catch {
      /* backend unreachable: stay signed out */
    }
    setReady(true);
  }, []);

  useEffect(() => {
    if (isGuestRoute) {
      setReady(true);
      return;
    }
    void refresh();
  }, [isGuestRoute, refresh]);

  const login = useCallback(async (loginId: string, password: string): Promise<AuthActionResult> => {
    try {
      const r = await api('/api/auth/login', { body: { loginId, password } });
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const nextAccount = (r.data?.account ?? null) as AuthAccount | null;
      const nextStudio = (r.data?.studio ?? null) as StudioSummary | null;
      setAccount(nextAccount);
      setStudio(nextStudio);
      setExpired(false);
      setReady(true);
      return { ok: true, account: nextAccount ?? undefined, studio: nextStudio ?? undefined };
    } catch {
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const signUp = useCallback(async (payload: SignUpPayload): Promise<AuthActionResult> => {
    try {
      const r = await api('/api/auth/signup', { body: payload });
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const nextAccount = (r.data?.account ?? null) as AuthAccount | null;
      const nextStudio = (r.data?.studio ?? null) as StudioSummary | null;
      setAccount(nextAccount);
      setStudio(nextStudio);
      setExpired(false);
      setReady(true);
      return { ok: true, account: nextAccount ?? undefined, studio: nextStudio ?? undefined };
    } catch {
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const logout = useCallback(async () => {
    try {
      await api('/api/auth/logout', { body: {} });
    } catch {
      /* ignore network failure on logout */
    }
    setAccount(null);
    setStudio(null);
    setExpired(false);
  }, []);

  const deleteStudio = useCallback(async (): Promise<string | null> => {
    try {
      const r = await api('/api/studio', { method: 'DELETE' });
      if (r.status === 401) {
        setAccount(null);
        setStudio(null);
        setExpired(true);
        return translateApiError(r);
      }
      if (!r.ok) return translateApiError(r);
      setAccount(null);
      setStudio(null);
      setExpired(false);
      return null;
    } catch {
      return translateApiError({ data: { code: 'NETWORK_ERROR' } });
    }
  }, []);

  const changePassword = useCallback(async (currentPassword: string, newPassword: string): Promise<string | null> => {
    try {
      const r = await api('/api/auth/password', { body: { currentPassword, newPassword } });
      if (r.status === 401) {
        setAccount(null);
        setStudio(null);
        setExpired(true);
        return translateApiError(r);
      }
      if (!r.ok) return translateApiError(r);
      return null;
    } catch {
      return translateApiError({ data: { code: 'NETWORK_ERROR' } });
    }
  }, []);

  /** Clears the unified session cleanly for ALL roles (Owner Admin, Co-Admin, Staff). */
  const markExpired = useCallback(() => {
    setAccount(null);
    setStudio(null);
    setExpired(true);
  }, []);

  const value = useMemo<AuthValue>(
    () => ({
      ready,
      account,
      studio,
      isAuthed: !!account,
      isAdmin: account?.role === 'OWNER_ADMIN' || account?.role === 'CO_ADMIN',
      isOwnerAdmin: account?.role === 'OWNER_ADMIN',
      isStaff: account?.role === 'STAFF',
      isPlatformAdmin: account?.role === 'PLATFORM_ADMIN',
      expired,
      markExpired,
      login,
      signUp,
      logout,
      deleteStudio,
      changePassword,
      refresh,
    }),
    [ready, account, studio, expired, markExpired, login, signUp, logout, deleteStudio, changePassword, refresh],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth(): AuthValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useAuth must be used inside AuthProvider');
  return v;
}
