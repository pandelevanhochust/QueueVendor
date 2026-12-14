'use client';

import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, errorMessage } from '@/lib/api';

interface AuthValue {
  /** First status check finished. */
  ready: boolean;
  staff: { authenticated: boolean; name: string };
  manager: { configured: boolean; authenticated: boolean };
  /** True when either role is signed in. */
  isAuthed: boolean;
  /** A saved session was rejected by the server (shows the "expired" message on the login screen). */
  expired: boolean;
  markExpired: () => void;
  staffLogin: (name: string, password: string) => Promise<string | null>;
  staffLogout: () => Promise<void>;
  /** Returns an error message, or null on success. */
  managerAccess: (setup: boolean, password: string) => Promise<string | null>;
  managerLogout: () => Promise<void>;
  refresh: () => Promise<void>;
}

const Ctx = createContext<AuthValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [ready, setReady] = useState(false);
  const [staff, setStaff] = useState({ authenticated: false, name: '' });
  const [manager, setManager] = useState({ configured: false, authenticated: false });
  const [expired, setExpired] = useState(false);

  const refresh = useCallback(async () => {
    try {
      const [s, m] = await Promise.all([api('/api/staff/status'), api('/api/manager/status')]);
      setStaff({ authenticated: !!s.data?.authenticated, name: s.data?.name || '' });
      setManager({ configured: !!m.data?.configured, authenticated: !!m.data?.authenticated });
    } catch {
      /* backend unreachable: stay signed out */
    }
    setReady(true);
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const staffLogin = useCallback(async (name: string, password: string) => {
    try {
      const r = await api('/api/staff/login', { body: { name, password } });
      if (!r.ok) return errorMessage(r, 'Không đăng nhập được');
      setStaff({ authenticated: true, name: r.data.name });
      setExpired(false);
      return null;
    } catch (e) {
      return (e as Error).message;
    }
  }, []);

  const staffLogout = useCallback(async () => {
    try {
      await api('/api/staff/logout', { body: {} });
    } catch {
      /* ignore */
    }
    window.location.reload();
  }, []);

  const managerAccess = useCallback(async (setup: boolean, password: string) => {
    try {
      const r = await api(setup ? '/api/manager/setup' : '/api/manager/login', { body: { password } });
      if (!r.ok) return errorMessage(r, 'Không đăng nhập được');
      setManager({ configured: true, authenticated: true });
      setExpired(false);
      return null;
    } catch (e) {
      return (e as Error).message;
    }
  }, []);

  const managerLogout = useCallback(async () => {
    try {
      await api('/api/manager/logout', { body: {} });
    } catch {
      /* ignore */
    }
    setManager((m) => ({ ...m, authenticated: false }));
  }, []);

  const markExpired = useCallback(() => {
    setStaff((s) => (s.authenticated ? { ...s, authenticated: false } : s));
    setExpired(true);
  }, []);

  const value = useMemo<AuthValue>(
    () => ({
      ready,
      staff,
      manager,
      isAuthed: staff.authenticated || manager.authenticated,
      expired,
      markExpired,
      staffLogin,
      staffLogout,
      managerAccess,
      managerLogout,
      refresh,
    }),
    [ready, staff, manager, expired, markExpired, staffLogin, staffLogout, managerAccess, managerLogout, refresh],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth(): AuthValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useAuth must be used inside AuthProvider');
  return v;
}
