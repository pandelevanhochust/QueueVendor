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
  BoardHold,
  BoardSession,
  BookingSegmentInput,
  BookingType,
  NextGuestReminder,
  OperatingDay,
  PendingCheckout,
  QueueBoardSnapshot,
  RoomQueueState,
  StudioRoom,
  UndoableEvent,
} from '@/lib/types';
import { useAuth } from './AuthContext';
import { useStudio } from './StudioContext';

const POLL_MS = 2000;
/** A hidden tab still polls, only slower, so that an online Booking can alert staff who are in another tab. */
const HIDDEN_POLL_MS = 15_000;

export interface CreateBookingResult {
  ok: boolean;
  booking?: BoardBooking;
  sessions?: BoardSession[];
  error?: string;
  code?: string;
}

export interface SessionActionResult {
  ok: boolean;
  changed?: boolean;
  session?: BoardSession;
  booking?: BoardBooking;
  error?: string;
  code?: string;
}

export interface UpdateBookingResult {
  ok: boolean;
  changed?: boolean;
  booking?: BoardBooking;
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
  roomQueueStates: RoomQueueState[];
  latestUndoableEvent: UndoableEvent | null;
  pendingCheckouts: PendingCheckout[];
  holds: BoardHold[];
  nextGuestReminders: NextGuestReminder[];
  overrunBookingIds: number[];
  overrunSessionIds: number[];
  revision: number;
  serverNow: string | null;
  clockOffsetMs: number;
  syncNow: () => Promise<void>;
  createBooking: (payload: {
    guestName?: string;
    staffNote?: string;
    type?: BookingType;
    segments: BookingSegmentInput[];
  }) => Promise<CreateBookingResult>;
  recordArrival: (bookingId: number) => Promise<SessionActionResult>;
  convertToLive: (bookingId: number) => Promise<SessionActionResult>;
  callNext: (
    roomId: number,
    options?: { sessionId?: number; override?: boolean },
  ) => Promise<SessionActionResult>;
  startSession: (sessionId: number) => Promise<SessionActionResult>;
  finishSession: (
    sessionId: number,
    options?: { callNext?: boolean },
  ) => Promise<SessionActionResult>;
  missedCall: (sessionId: number) => Promise<SessionActionResult>;
  undoEvent: (eventId: number) => Promise<SessionActionResult>;
  cancelSession: (sessionId: number) => Promise<SessionActionResult>;
  noShowSession: (sessionId: number) => Promise<SessionActionResult>;
  moveSession: (
    sessionId: number,
    payload: { roomId?: number; scheduledStart: string; override?: boolean },
  ) => Promise<SessionActionResult>;
  updateBooking: (
    bookingId: number,
    payload: { guestName?: string; staffNote?: string },
  ) => Promise<UpdateBookingResult>;
  verifyPayment: (bookingId: number) => Promise<SessionActionResult>;
  confirmCheckoutPayment: (token: string) => Promise<SessionActionResult>;
  rejectCheckoutPayment: (token: string, reason?: string) => Promise<SessionActionResult>;
  markOnlineBookingsSeen: (bookingIds: number[]) => Promise<SessionActionResult>;
  /** Booking the Queue Board should open next, for example from the notification bell. */
  focusedBookingId: number | null;
  focusBooking: (bookingId: number | null) => void;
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
  const [roomQueueStates, setRoomQueueStates] = useState<RoomQueueState[]>([]);
  const [latestUndoableEvent, setLatestUndoableEvent] = useState<UndoableEvent | null>(null);
  const [pendingCheckouts, setPendingCheckouts] = useState<PendingCheckout[]>([]);
  const [focusedBookingId, focusBooking] = useState<number | null>(null);
  const [holds, setHolds] = useState<BoardHold[]>([]);
  const [nextGuestReminders, setNextGuestReminders] = useState<NextGuestReminder[]>([]);
  const [overrunBookingIds, setOverrunBookingIds] = useState<number[]>([]);
  const [overrunSessionIds, setOverrunSessionIds] = useState<number[]>([]);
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

  const adoptDerivedSignals = useCallback((snap: QueueBoardSnapshot) => {
    if (Array.isArray(snap.roomQueueStates)) {
      setRoomQueueStates(snap.roomQueueStates);
    }
    if ('latestUndoableEvent' in snap) {
      setLatestUndoableEvent(snap.latestUndoableEvent ?? null);
    }
    if (Array.isArray(snap.pendingCheckouts)) {
      setPendingCheckouts(snap.pendingCheckouts);
    }
    if (Array.isArray(snap.nextGuestReminders)) {
      setNextGuestReminders(snap.nextGuestReminders);
    }
    if (Array.isArray(snap.overrunBookingIds)) {
      const bookingSet = new Set(snap.overrunBookingIds);
      setOverrunBookingIds(snap.overrunBookingIds);
      if (snap.unchanged) {
        setBookings((prev) =>
          prev.map((b) =>
            Boolean(b.overrunWarning) === bookingSet.has(b.id)
              ? b
              : { ...b, overrunWarning: bookingSet.has(b.id) },
          ),
        );
      }
    }
    if (Array.isArray(snap.overrunSessionIds)) {
      const sessionSet = new Set(snap.overrunSessionIds);
      setOverrunSessionIds(snap.overrunSessionIds);
      if (snap.unchanged) {
        setSessions((prev) =>
          prev.map((s) =>
            Boolean(s.overrunWarning) === sessionSet.has(s.id)
              ? s
              : { ...s, overrunWarning: sessionSet.has(s.id) },
          ),
        );
      }
    }
  }, []);

  const adoptSnapshot = useCallback(
    (snap: QueueBoardSnapshot) => {
      if (snap.serverNow) updateServerClock(snap.serverNow);
      adoptDerivedSignals(snap);
      if (snap.unchanged) {
        // A hold runs out by itself, without a new board revision.
        const serverMs = Date.parse(snap.serverNow);
        setHolds((prev) =>
          prev.some((h) => Date.parse(h.expiresAt) <= serverMs)
            ? prev.filter((h) => Date.parse(h.expiresAt) > serverMs)
            : prev,
        );
        return;
      }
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
      setHolds(snap.holds ?? []);
    },
    [adoptDerivedSignals, updateServerClock],
  );

  const syncNow = useCallback(async () => {
    if (!authRef.current.isAuthed || authRef.current.isPlatformAdmin) return;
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
    if (!auth.isAuthed || auth.isPlatformAdmin) {
      revisionRef.current = -1;
      dayDateRef.current = null;
      setReady(false);
      setOffline(false);
      setOperatingDay(null);
      setRooms([]);
      setBookings([]);
      setSessions([]);
      setRoomQueueStates([]);
      setLatestUndoableEvent(null);
      setPendingCheckouts([]);
      setHolds([]);
      setNextGuestReminders([]);
      setOverrunBookingIds([]);
      setOverrunSessionIds([]);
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
      .map(
        (r) =>
          `${r.id}:${r.name}:${r.active}:${r.displayOrder}:${r.defaultDurationMinutes}:${r.fixedDuration}:${(r.themes ?? [])
            .map((th) => `${th.id}-${th.name}-${th.previewUrl}`)
            .join(',')}`,
      )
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
    if (!auth.isAuthed || auth.isPlatformAdmin || !ready) return;
    let busy = false;
    let lastPollAt = 0;
    const poll = async () => {
      if (busy || pendingRef.current > 0) return;
      if (document.hidden && Date.now() - lastPollAt < HIDDEN_POLL_MS) return;
      busy = true;
      lastPollAt = Date.now();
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
          adoptSnapshot(r.data);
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
  }, [auth.isAuthed, ready, adoptSnapshot, syncNow]);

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

  const runSessionAction = useCallback(
    async (url: string, body?: unknown): Promise<SessionActionResult> => {
      pendingRef.current++;
      try {
        const r = await api(url, { method: 'POST', body });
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
          changed: Boolean(r.data?.changed),
          session: r.data?.session as BoardSession | undefined,
          booking: r.data?.booking as BoardBooking | undefined,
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

  const recordArrival = useCallback(
    (bookingId: number) => runSessionAction(`/api/board/bookings/${bookingId}/arrival`),
    [runSessionAction],
  );

  const convertToLive = useCallback(
    (bookingId: number) => runSessionAction(`/api/board/bookings/${bookingId}/convert-to-live`),
    [runSessionAction],
  );

  const callNext = useCallback(
    (roomId: number, options?: { sessionId?: number; override?: boolean }) =>
      runSessionAction(`/api/board/rooms/${roomId}/call-next`, options ?? {}),
    [runSessionAction],
  );

  const startSession = useCallback(
    (sessionId: number) => runSessionAction(`/api/board/sessions/${sessionId}/start`),
    [runSessionAction],
  );

  const finishSession = useCallback(
    (sessionId: number, options?: { callNext?: boolean }) =>
      runSessionAction(`/api/board/sessions/${sessionId}/finish`, options ?? {}),
    [runSessionAction],
  );

  const missedCall = useCallback(
    (sessionId: number) => runSessionAction(`/api/board/sessions/${sessionId}/missed-call`),
    [runSessionAction],
  );

  const undoEvent = useCallback(
    (eventId: number) => runSessionAction(`/api/board/session-events/${eventId}/undo`),
    [runSessionAction],
  );

  const cancelSession = useCallback(
    (sessionId: number) => runSessionAction(`/api/board/sessions/${sessionId}/cancel`),
    [runSessionAction],
  );

  const noShowSession = useCallback(
    (sessionId: number) => runSessionAction(`/api/board/sessions/${sessionId}/no-show`),
    [runSessionAction],
  );

  const moveSession = useCallback<BoardValue['moveSession']>(
    (sessionId, payload) => runSessionAction(`/api/board/sessions/${sessionId}/move`, payload),
    [runSessionAction],
  );

  const verifyPayment = useCallback(
    (bookingId: number) => runSessionAction(`/api/board/bookings/${bookingId}/payment-verified`),
    [runSessionAction],
  );

  const confirmCheckoutPayment = useCallback(
    (token: string) =>
      runSessionAction(`/api/board/checkouts/${encodeURIComponent(token)}/confirm-payment`),
    [runSessionAction],
  );

  const rejectCheckoutPayment = useCallback(
    (token: string, reason?: string) =>
      runSessionAction(`/api/board/checkouts/${encodeURIComponent(token)}/reject-payment`, {
        reason,
      }),
    [runSessionAction],
  );

  const markOnlineBookingsSeen = useCallback(
    (bookingIds: number[]) => runSessionAction('/api/board/online-bookings/seen', { bookingIds }),
    [runSessionAction],
  );

  const updateBooking = useCallback<BoardValue['updateBooking']>(
    async (bookingId, payload) => {
      pendingRef.current++;
      try {
        const r = await api(`/api/board/bookings/${bookingId}`, { method: 'PATCH', body: payload });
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
          changed: Boolean(r.data?.changed),
          booking: r.data?.booking as BoardBooking | undefined,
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
      roomQueueStates,
      latestUndoableEvent,
      pendingCheckouts,
      holds,
      nextGuestReminders,
      overrunBookingIds,
      overrunSessionIds,
      revision,
      serverNow,
      clockOffsetMs,
      syncNow,
      createBooking,
      recordArrival,
      convertToLive,
      callNext,
      startSession,
      finishSession,
      missedCall,
      undoEvent,
      cancelSession,
      noShowSession,
      moveSession,
      updateBooking,
      verifyPayment,
      confirmCheckoutPayment,
      rejectCheckoutPayment,
      markOnlineBookingsSeen,
      focusedBookingId,
      focusBooking,
    }),
    [
      ready,
      offline,
      operatingDay,
      rooms,
      bookings,
      sessions,
      roomQueueStates,
      latestUndoableEvent,
      pendingCheckouts,
      holds,
      nextGuestReminders,
      overrunBookingIds,
      overrunSessionIds,
      revision,
      serverNow,
      clockOffsetMs,
      syncNow,
      createBooking,
      recordArrival,
      convertToLive,
      callNext,
      startSession,
      finishSession,
      missedCall,
      undoEvent,
      cancelSession,
      noShowSession,
      moveSession,
      updateBooking,
      verifyPayment,
      confirmCheckoutPayment,
      rejectCheckoutPayment,
      markOnlineBookingsSeen,
      focusedBookingId,
    ],
  );

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useBoard(): BoardValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useBoard must be used inside BoardProvider');
  return v;
}
