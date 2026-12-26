'use client';

import { usePathname, useRouter } from 'next/navigation';
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { api, translateApiError } from '@/lib/api';
import type {
  AdminTab,
  CleaningStatus,
  NavSection,
  OperatingDay,
  StudioRoom,
  StudioSettings,
} from '@/lib/types';
import { useAuth } from './AuthContext';

export interface RoomInput {
  name: string;
  description?: string;
  backdropTheme?: string;
  defaultDurationMinutes?: number;
  displayOrder?: number;
}

export interface StudioActionResult<T = void> {
  ok: boolean;
  data?: T;
  error?: string;
}

interface StudioValue {
  ready: boolean;
  rooms: StudioRoom[];
  activeRooms: StudioRoom[];
  operatingDay: OperatingDay | null;
  settings: StudioSettings | null;
  cleaningStatus: CleaningStatus | null;
  cleaningBusy: boolean;
  connectionStatus: 'online' | 'offline';
  activeSection: NavSection;
  setActiveSection: (section: NavSection) => void;
  adminTab: AdminTab;
  setAdminTab: (tab: AdminTab) => void;
  quickSetupSkipped: boolean;
  skipQuickSetup: () => void;
  resumeQuickSetup: () => void;
  refreshStudio: () => Promise<void>;
  refreshCleaning: () => Promise<void>;
  completeCleaning: (opts?: {
    taskId?: number;
    completedItems?: string[];
  }) => Promise<StudioActionResult<CleaningStatus>>;
  snoozeCleaning: () => Promise<StudioActionResult<CleaningStatus>>;
  updateStudioSettings: (payload: {
    name?: string;
    defaultOpenTime?: string;
    defaultCloseTime?: string;
    cleaningEnabled?: boolean;
    cleaningIntervalMinutes?: number;
    cleaningChecklist?: string[];
  }) => Promise<StudioActionResult<StudioSettings>>;
  createRoom: (payload: RoomInput) => Promise<StudioActionResult<StudioRoom>>;
  updateRoom: (id: number, payload: Partial<RoomInput>) => Promise<StudioActionResult<StudioRoom>>;
  reorderRooms: (roomIds: number[]) => Promise<StudioActionResult<StudioRoom[]>>;
  archiveRoom: (id: number) => Promise<StudioActionResult<StudioRoom>>;
  restoreRoom: (id: number) => Promise<StudioActionResult<StudioRoom>>;
  deleteRoom: (id: number) => Promise<StudioActionResult>;
}

const Ctx = createContext<StudioValue | null>(null);

const skipKeyFor = (studioId: number | undefined): string =>
  `favori_quick_setup_skipped_${studioId ?? 'default'}`;

const SECTION_PATH: Record<NavSection, string> = {
  queue: '/queue',
  shifts: '/shifts',
  guests: '/guests',
  admin: '/admin',
};

function sectionFromPathname(pathname: string | null): NavSection {
  if (!pathname) return 'queue';
  if (pathname === '/shifts' || pathname.startsWith('/shifts/')) return 'shifts';
  if (pathname === '/guests' || pathname.startsWith('/guests/')) return 'guests';
  if (pathname === '/admin' || pathname.startsWith('/admin/')) return 'admin';
  return 'queue';
}

function adminTabFromPathname(pathname: string | null, isAdmin: boolean): AdminTab {
  if (!isAdmin) return 'guest-preview';
  if (!pathname) return 'rooms-hours';
  if (pathname === '/admin/team' || pathname.startsWith('/admin/team/')) return 'team';
  if (pathname === '/admin/reports' || pathname.startsWith('/admin/reports/')) return 'reports';
  if (pathname === '/admin/guest-preview' || pathname.startsWith('/admin/guest-preview/')) {
    return 'guest-preview';
  }
  return 'rooms-hours';
}

export function StudioProvider({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const pathname = usePathname();
  const router = useRouter();
  const authRef = useRef(auth);
  authRef.current = auth;

  const [ready, setReady] = useState(false);
  const [rooms, setRooms] = useState<StudioRoom[]>([]);
  const [operatingDay, setOperatingDay] = useState<OperatingDay | null>(null);
  const [settings, setSettings] = useState<StudioSettings | null>(null);
  const [cleaningStatus, setCleaningStatus] = useState<CleaningStatus | null>(null);
  const [cleaningBusy, setCleaningBusy] = useState(false);
  const [connectionStatus, setConnectionStatus] = useState<'online' | 'offline'>('online');
  const [quickSetupSkipped, setQuickSetupSkipped] = useState(false);

  const studioId = auth.studio?.id;
  const activeSection = useMemo(() => sectionFromPathname(pathname), [pathname]);
  const adminTab = useMemo(
    () => adminTabFromPathname(pathname, auth.isAdmin),
    [pathname, auth.isAdmin],
  );

  // Enforce role gating: STAFF may open Studio Admin strictly to view Guest Screen Preview
  const setActiveSection = useCallback(
    (section: NavSection) => {
      if (section === 'admin' && !authRef.current.isAdmin) {
        router.push('/admin/guest-preview');
        return;
      }
      router.push(SECTION_PATH[section]);
    },
    [router],
  );

  const setAdminTab = useCallback(
    (tab: AdminTab) => {
      const targetTab: AdminTab = authRef.current.isAdmin ? tab : 'guest-preview';
      router.push(`/admin/${targetTab}`);
    },
    [router],
  );

  useEffect(() => {
    if (!auth.isAuthed) {
      setReady(false);
      setRooms([]);
      setOperatingDay(null);
      setSettings(null);
      setCleaningStatus(null);
      setCleaningBusy(false);
      setConnectionStatus('online');
      return;
    }
    try {
      const skipped = window.localStorage.getItem(skipKeyFor(studioId)) === '1';
      setQuickSetupSkipped(skipped);
    } catch {
      setQuickSetupSkipped(false);
    }
  }, [auth.isAuthed, studioId]);

  const refreshCleaning = useCallback(async () => {
    if (!authRef.current.isAuthed) return;
    try {
      const r = await api('/api/cleaning/status');
      if (r.status === 401) {
        authRef.current.markExpired();
        return;
      }
      if (r.ok && r.data && typeof r.data.status === 'string') {
        setCleaningStatus(r.data as CleaningStatus);
      }
    } catch {
      /* ignore transient/unmocked cleaning poll errors */
    }
  }, []);

  const refreshStudio = useCallback(async () => {
    if (!authRef.current.isAuthed) return;
    try {
      const [roomsRes, dayRes, settingsRes] = await Promise.all([
        api('/api/rooms'),
        api('/api/operating-day/today'),
        api('/api/studio/settings'),
      ]);
      if (roomsRes.status === 401 || dayRes.status === 401 || settingsRes.status === 401) {
        authRef.current.markExpired();
        return;
      }
      if (roomsRes.ok && Array.isArray(roomsRes.data?.rooms)) {
        setRooms(roomsRes.data.rooms as StudioRoom[]);
      }
      if (dayRes.ok && dayRes.data?.dayDate) {
        setOperatingDay(dayRes.data as OperatingDay);
      }
      if (settingsRes.ok && settingsRes.data?.defaultOpenTime) {
        setSettings(settingsRes.data as StudioSettings);
      }
      setConnectionStatus('online');
      void refreshCleaning();
    } catch {
      setConnectionStatus('offline');
    } finally {
      setReady(true);
    }
  }, [refreshCleaning]);

  useEffect(() => {
    if (!auth.isAuthed) return;
    void refreshStudio();
  }, [auth.isAuthed, studioId, refreshStudio]);

  // Gentle shared Cleaning Task polling (15s + focus/online)
  useEffect(() => {
    if (!auth.isAuthed) return;
    const tick = () => {
      if (!document.hidden) void refreshCleaning();
    };
    const id = window.setInterval(tick, 15_000);
    window.addEventListener('focus', tick);
    document.addEventListener('visibilitychange', tick);
    return () => {
      window.clearInterval(id);
      window.removeEventListener('focus', tick);
      document.removeEventListener('visibilitychange', tick);
    };
  }, [auth.isAuthed, studioId, refreshCleaning]);

  const completeCleaning = useCallback<StudioValue['completeCleaning']>(async (opts) => {
    setCleaningBusy(true);
    try {
      const r = await api('/api/cleaning/complete', {
        method: 'POST',
        body: {
          taskId: opts?.taskId,
          completedItems: opts?.completedItems,
        },
      });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const next = r.data as CleaningStatus;
      setCleaningStatus(next);
      return { ok: true, data: next };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    } finally {
      setCleaningBusy(false);
    }
  }, []);

  const snoozeCleaning = useCallback<StudioValue['snoozeCleaning']>(async () => {
    setCleaningBusy(true);
    try {
      const r = await api('/api/cleaning/snooze', { method: 'POST', body: {} });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const next = r.data as CleaningStatus;
      setCleaningStatus(next);
      return { ok: true, data: next };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    } finally {
      setCleaningBusy(false);
    }
  }, []);

  // Listen to browser online/offline transitions
  useEffect(() => {
    const onOffline = () => setConnectionStatus('offline');
    const onOnline = () => {
      void refreshStudio();
    };
    window.addEventListener('offline', onOffline);
    window.addEventListener('online', onOnline);
    return () => {
      window.removeEventListener('offline', onOffline);
      window.removeEventListener('online', onOnline);
    };
  }, [refreshStudio]);

  const skipQuickSetup = useCallback(() => {
    setQuickSetupSkipped(true);
    try {
      window.localStorage.setItem(skipKeyFor(studioId), '1');
    } catch {
      /* ignore storage failure */
    }
  }, [studioId]);

  const resumeQuickSetup = useCallback(() => {
    setQuickSetupSkipped(false);
    try {
      window.localStorage.removeItem(skipKeyFor(studioId));
    } catch {
      /* ignore storage failure */
    }
  }, [studioId]);

  const updateStudioSettings = useCallback<StudioValue['updateStudioSettings']>(
    async (payload) => {
      try {
        const r = await api('/api/studio/settings', { method: 'PATCH', body: payload });
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r) };
        }
        const updated = r.data as StudioSettings;
        setSettings(updated);
        await Promise.all([authRef.current.refresh(), refreshStudio(), refreshCleaning()]);
        return { ok: true, data: updated };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      }
    },
    [refreshStudio],
  );

  const createRoom = useCallback<StudioValue['createRoom']>(async (payload) => {
    try {
      const r = await api('/api/rooms', { method: 'POST', body: payload });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const created = r.data as StudioRoom;
      setRooms((prev) => [...prev, created].sort((a, b) => a.displayOrder - b.displayOrder || a.id - b.id));
      setConnectionStatus('online');
      return { ok: true, data: created };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const updateRoom = useCallback<StudioValue['updateRoom']>(async (id, payload) => {
    try {
      const r = await api(`/api/rooms/${id}`, { method: 'PATCH', body: payload });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const updated = r.data as StudioRoom;
      setRooms((prev) =>
        prev
          .map((item) => (item.id === id ? updated : item))
          .sort((a, b) => a.displayOrder - b.displayOrder || a.id - b.id),
      );
      return { ok: true, data: updated };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const reorderRooms = useCallback<StudioValue['reorderRooms']>(async (roomIds) => {
    try {
      const r = await api('/api/rooms/reorder', { method: 'POST', body: { roomIds } });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const next = (r.data?.rooms ?? []) as StudioRoom[];
      setRooms(next);
      return { ok: true, data: next };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const archiveRoom = useCallback<StudioValue['archiveRoom']>(async (id) => {
    try {
      const r = await api(`/api/rooms/${id}/archive`, { method: 'POST', body: {} });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const updated = r.data as StudioRoom;
      setRooms((prev) => prev.map((item) => (item.id === id ? updated : item)));
      return { ok: true, data: updated };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const restoreRoom = useCallback<StudioValue['restoreRoom']>(async (id) => {
    try {
      const r = await api(`/api/rooms/${id}/restore`, { method: 'POST', body: {} });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      const updated = r.data as StudioRoom;
      setRooms((prev) => prev.map((item) => (item.id === id ? updated : item)));
      return { ok: true, data: updated };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const deleteRoom = useCallback<StudioValue['deleteRoom']>(async (id) => {
    try {
      const r = await api(`/api/rooms/${id}`, { method: 'DELETE' });
      if (r.status === 401) {
        authRef.current.markExpired();
        return { ok: false, error: translateApiError(r) };
      }
      if (!r.ok) {
        return { ok: false, error: translateApiError(r) };
      }
      setRooms((prev) => prev.filter((item) => item.id !== id));
      return { ok: true };
    } catch {
      setConnectionStatus('offline');
      return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
    }
  }, []);

  const activeRooms = useMemo(() => rooms.filter((r) => r.active), [rooms]);

  const value = useMemo<StudioValue>(
    () => ({
      ready,
      rooms,
      activeRooms,
      operatingDay,
      settings,
      cleaningStatus,
      cleaningBusy,
      connectionStatus,
      activeSection,
      setActiveSection,
      adminTab,
      setAdminTab,
      quickSetupSkipped,
      skipQuickSetup,
      resumeQuickSetup,
      refreshStudio,
      refreshCleaning,
      completeCleaning,
      snoozeCleaning,
      updateStudioSettings,
      createRoom,
      updateRoom,
      reorderRooms,
      archiveRoom,
      restoreRoom,
      deleteRoom,
    }),
    [
      ready,
      rooms,
      activeRooms,
      operatingDay,
      settings,
      cleaningStatus,
      cleaningBusy,
      connectionStatus,
      activeSection,
      setActiveSection,
      adminTab,
      setAdminTab,
      quickSetupSkipped,
      skipQuickSetup,
      resumeQuickSetup,
      refreshStudio,
      refreshCleaning,
      completeCleaning,
      snoozeCleaning,
      updateStudioSettings,
      createRoom,
      updateRoom,
      reorderRooms,
      archiveRoom,
      restoreRoom,
      deleteRoom,
    ],
  );

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useStudio(): StudioValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useStudio must be used inside StudioProvider');
  return v;
}
