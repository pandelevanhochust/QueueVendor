'use client';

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
  BoardBooking,
  BoardSession,
  BookingSegmentInput,
  OperatingDay,
  QueueBoardSnapshot,
  StudioRoom,
} from '@/lib/types';
import { useAuth } from './AuthContext';
import { useStudio } from './StudioContext';

const POLL_MS = 2000;

export interface CreateBookingResult {
  ok: boolean;
  booking?: BoardBooking;
  sessions?: BoardSession[];
  error?: string;
  code?: string;
}

interface BoardValue {
  ready: boolean;
  offline: boolean;
  operatingDay: OperatingDay | null;
  rooms: StudioRoom[];
  bookings: BoardBooking[];
  sessions: BoardSession[];
  revision: number;
  serverNow: string | null;
  clockOffsetMs: number;
  syncNow: () => Promise<void>;
  createBooking: (payload: {
    guestName?: string;
    staffNote?: string;
    segments: BookingSegmentInput[];
  }) => Promise<CreateBookingResult>;
}

const Ctx = createContext<BoardValue | null>(null);

export function BoardProvider({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const studio = useStudio();
  const authRef = useRef(auth);
  authRef.current = auth;

  const [ready, setReady] = useState(false);
  const [offline, setOffline] = useState(false);
  const [operatingDay, setOperatingDay] = useState<OperatingDay | null>(null);
  const [rooms, setRooms] = useState<StudioRoom[]>([]);
  const [bookings, setBookings] = useState<BoardBooking[]>([]);
  const [sessions, setSessions] = useState<BoardSession[]>([]);
  const [revision, setRevision] = useState<number>(-1);
  const [serverNow, setServerNow] = useState<string | null>(null);
  const [clockOffsetMs, setClockOffsetMs] = useState<number>(0);

  const revisionRef = useRef<number>(-1);
  const dayDateRef = useRef<string | null>(null);
  const pendingRef = useRef<number>(0);

  const updateServerClock = useCallback((iso?: string | null) => {
    if (!iso) return;
    const parsed = Date.parse(iso);
    if (!Number.isNaN(parsed)) {
      setServerNow(iso);
      setClockOffsetMs(parsed - Date.now());
    }
  }, []);

  const adoptSnapshot = useCallback(
    (snap: QueueBoardSnapshot) => {
      if (snap.serverNow) updateServerClock(snap.serverNow);
      if (snap.unchanged) return;
      if (typeof snap.revision === 'number' && snap.revision < revisionRef.current) {
        if (snap.operatingDay?.dayDate && snap.operatingDay.dayDate === dayDateRef.current) {
          return;
        }
      }
      if (typeof snap.revision === 'number') {
        revisionRef.current = snap.revision;
        setRevision(snap.revision);
      }
      if (snap.operatingDay) {
        dayDateRef.current = snap.operatingDay.dayDate;
        setOperatingDay(snap.operatingDay);
      }
      if (Array.isArray(snap.rooms)) setRooms(snap.rooms);
      if (Array.isArray(snap.bookings)) setBookings(snap.bookings);
      if (Array.isArray(snap.sessions)) setSessions(snap.sessions);
    },
    [updateServerClock],
  );

  const syncNow = useCallback(async () => {
    if (!authRef.current.isAuthed) return;
    try {
      const r = await api<QueueBoardSnapshot>('/api/board');
      if (r.status === 401) {
        authRef.current.markExpired();
        return;
      }
      if (!r.ok || !r.data) {
        setOffline(true);
        return;
      }
      adoptSnapshot(r.data);
      setOffline(false);
    } catch {
      setOffline(true);
    } finally {
      setReady(true);
    }
  }, [adoptSnapshot]);

  // Reset on sign-out / studio switch
  useEffect(() => {
    if (!auth.isAuthed) {
      revisionRef.current = -1;
      dayDateRef.current = null;
      setReady(false);
      setOffline(false);
      setOperatingDay(null);
      setRooms([]);
      setBookings([]);
      setSessions([]);
      setRevision(-1);
      setServerNow(null);
      setClockOffsetMs(0);
      return;
    }
    void syncNow();
  }, [auth.isAuthed, auth.studio?.id, syncNow]);

  // Re-sync board whenever Studio Admin or Quick Setup changes Rooms or Operating Hours
  const studioSyncKey = useMemo(() => {
    const roomSig = studio.rooms
      .map((r) => `${r.id}:${r.name}:${r.active}:${r.displayOrder}:${r.defaultDurationMinutes}`)
      .join('|');
    const hoursSig = `${studio.settings?.defaultOpenTime ?? ''}-${studio.settings?.defaultCloseTime ?? ''}`;
    return `${roomSig}::${hoursSig}`;
  }, [studio.rooms, studio.settings?.defaultOpenTime, studio.settings?.defaultCloseTime]);

  const prevSyncKeyRef = useRef<string>('');
  useEffect(() => {
    if (!auth.isAuthed || !studio.ready) return;
    if (prevSyncKeyRef.current && prevSyncKeyRef.current !== studioSyncKey) {
      void syncNow();
    }
    prevSyncKeyRef.current = studioSyncKey;
  }, [auth.isAuthed, studio.ready, studioSyncKey, syncNow]);

  // 2-second foreground delta polling (?since=<revision>)
  useEffect(() => {
    if (!auth.isAuthed || !ready) return;
    let busy = false;
    const poll = async () => {
      if (busy || document.hidden || pendingRef.current > 0) return;
      busy = true;
      try {
        const sinceQuery = revisionRef.current >= 0 ? `?since=${revisionRef.current}` : '';
        const r = await api<QueueBoardSnapshot>(`/api/board${sinceQuery}`);
        if (r.status === 401) {
          authRef.current.markExpired();
          return;
        }
        if (!r.ok || !r.data) {
          setOffline(true);
          return;
        }
        setOffline(false);
        if (r.data.unchanged) {
          updateServerClock(r.data.serverNow);
          if (r.data.dayDate && dayDateRef.current && r.data.dayDate !== dayDateRef.current) {
            await syncNow();
          }
        } else if (pendingRef.current === 0) {
          adoptSnapshot(r.data);
        }
      } catch {
        setOffline(true);
      } finally {
        busy = false;
      }
    };

    const intervalId = setInterval(() => void poll(), POLL_MS);
    const wake = () => {
      if (!document.hidden) void poll();
    };
    const onOffline = () => setOffline(true);
    document.addEventListener('visibilitychange', wake);
    window.addEventListener('focus', wake);
    window.addEventListener('online', wake);
    window.addEventListener('offline', onOffline);
    return () => {
      clearInterval(intervalId);
      document.removeEventListener('visibilitychange', wake);
      window.removeEventListener('focus', wake);
      window.removeEventListener('online', wake);
      window.removeEventListener('offline', onOffline);
    };
  }, [auth.isAuthed, ready, adoptSnapshot, updateServerClock, syncNow]);

  const createBooking = useCallback<BoardValue['createBooking']>(
    async (payload) => {
      pendingRef.current++;
      try {
        const r = await api('/api/board/bookings', { method: 'POST', body: payload });
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r), code: r.data?.code };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r), code: r.data?.code };
        }
        setOffline(false);
        if (r.data?.board) {
          adoptSnapshot(r.data.board as QueueBoardSnapshot);
        } else {
          await syncNow();
        }
        return {
          ok: true,
          booking: r.data?.booking as BoardBooking | undefined,
          sessions: r.data?.sessions as BoardSession[] | undefined,
        };
      } catch {
        setOffline(true);
        return {
          ok: false,
          error: translateApiError({ data: { code: 'NETWORK_ERROR' } }),
          code: 'NETWORK_ERROR',
        };
      } finally {
        pendingRef.current--;
      }
    },
    [adoptSnapshot, syncNow],
  );

  const value = useMemo<BoardValue>(
    () => ({
      ready,
      offline,
      operatingDay,
      rooms,
      bookings,
      sessions,
      revision,
      serverNow,
      clockOffsetMs,
      syncNow,
      createBooking,
    }),
    [
      ready,
      offline,
      operatingDay,
      rooms,
      bookings,
      sessions,
      revision,
      serverNow,
      clockOffsetMs,
      syncNow,
      createBooking,
    ],
  );

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useBoard(): BoardValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useBoard must be used inside BoardProvider');
  return v;
}
