'use client';

import { App } from 'antd';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { api, errorMessage, type ApiResult } from '@/lib/api';
import { canStartRound, findRoundByNumber, nextReadyInRoom, roomStartAvailable, roundsAhead, seedState } from '@/lib/queue';
import type { ActiveGuest, QueueOption, QueueState } from '@/lib/types';
import { TIMES } from '@/lib/time';
import { useAuth } from './AuthContext';

export type ModalState =
  | { type: 'booking'; idx: number; time: string }
  | { type: 'round'; idx: number; time: string }
  | { type: 'qr'; number: number; name: string; time: string }
  | { type: 'changeTime'; idx: number; time: string }
  | { type: 'override'; idx: number; time: string }
  | { type: 'roundReminder'; number: number }
  | { type: 'shift' }
  | { type: 'changePassword' }
  | { type: 'team' }
  | { type: 'managerRooms' }
  | { type: 'managerStorage' };

export type View = 'staff' | 'guest';

/** How often staff devices ask the server whether the board changed. */
const POLL_MS = 2000;

interface Snapshot {
  options: QueueOption[];
  nextGuest: number;
  checkedIn: string[];
  revision: number;
}

interface QueueValue extends QueueState {
  booted: boolean;
  view: View;
  setView: (v: View) => void;
  modal: ModalState | null;
  openModal: (m: ModalState) => void;
  closeModal: () => void;
  toast: (text: string) => void;
  /** Local-only change (e.g. which guest the QR/preview is about). Board changes go through the actions below. */
  commit: (patch: Partial<QueueState>) => void;
  /** Re-read the board from the server right now. */
  syncNow: () => Promise<void>;
  cleaning: boolean;
  setCleaning: (v: boolean) => void;
  createBooking: (args: { idx: number; time: string; rounds: number; name: string }) => Promise<boolean>;
  markRound: (idx: number, time: string, action: 'get in now' | 'done') => void;
  expireRound: (idx: number, time: string) => void;
  moveRound: (idx: number, oldTime: string, newTime: string, opts?: { manager?: boolean }) => Promise<boolean>;
  shiftAction: (name: string, action: 'in' | 'out') => Promise<boolean>;
  prepareGuestFor: (idx: number, time: string) => ActiveGuest;
}

const Ctx = createContext<QueueValue | null>(null);

export function QueueProvider({ children }: { children: ReactNode }) {
  const { message } = App.useApp();
  const auth = useAuth();
  const [state, setState] = useState<QueueState>(seedState);
  const ref = useRef(state);
  const revisionRef = useRef(-1);
  const pending = useRef(0); // board actions in flight; polling waits so it cannot flicker over optimistic changes
  const [booted, setBooted] = useState(false);
  const [view, setView] = useState<View>('staff');
  const [modal, setModal] = useState<ModalState | null>(null);
  const [cleaning, setCleaning] = useState(false);
  const reminderTimers = useRef(new Map<number, ReturnType<typeof setTimeout>>());
  const bootStarted = useRef(false);
  const authRef = useRef(auth);
  authRef.current = auth;

  const toast = useCallback((text: string) => {
    message.open({ content: text, duration: 2.7 });
  }, [message]);

  const commit = useCallback((patch: Partial<QueueState>) => {
    ref.current = { ...ref.current, ...patch };
    setState(ref.current);
  }, []);

  const openModal = useCallback((m: ModalState) => setModal(m), []);
  const closeModal = useCallback(() => setModal(null), []);

  /** Take the server's board (ignoring anything older than what we already have). */
  const adopt = useCallback((snap: Snapshot) => {
    if (snap.revision < revisionRef.current) return;
    revisionRef.current = snap.revision;
    commit({ options: snap.options, nextGuest: snap.nextGuest, checkedIn: snap.checkedIn });
  }, [commit]);

  const syncNow = useCallback(async () => {
    try {
      const r = await api('/api/state');
      if (r.status === 401) authRef.current.markExpired();
      else if (r.ok && Array.isArray(r.data?.options)) adopt(r.data);
    } catch {
      /* offline: the poll loop keeps trying */
    }
  }, [adopt]);

  // ---- reset board boot state cleanly on sign-out / session expiry ---------------------------------
  useEffect(() => {
    if (!auth.isAuthed) {
      bootStarted.current = false;
      revisionRef.current = -1;
      setBooted(false);
      setModal(null);
    }
  }, [auth.isAuthed]);

  // ---- first load: read the board, or publish the demo board if the server has none -----------------
  useEffect(() => {
    if (!auth.isAuthed || bootStarted.current) return;
    bootStarted.current = true;
    (async () => {
      try {
        const r = await api('/api/state');
        if (r.status === 401) {
          authRef.current.markExpired();
          return;
        }
        if (r.ok && r.data) {
          if (Array.isArray(r.data.options)) {
            adopt(r.data);
          } else {
            const seed = seedState();
            const saved = await api('/api/state', {
              body: { options: seed.options, nextGuest: seed.nextGuest, checkedIn: r.data.checkedIn ?? seed.checkedIn, baseRevision: r.data.revision },
            });
            if (saved.status === 401) {
              authRef.current.markExpired();
              return;
            }
            if (saved.ok) {
              revisionRef.current = saved.data.revision;
              commit({ options: seed.options, nextGuest: seed.nextGuest, checkedIn: r.data.checkedIn ?? seed.checkedIn });
            } else {
              await syncNow(); // another device seeded it first
            }
          }
        }
      } catch {
        toast('Không kết nối được máy chủ dùng chung');
      }
      setBooted(true);
    })();
  }, [auth.isAuthed, adopt, commit, syncNow, toast]);

  // ---- live updates: ask "anything new since revision N?" every couple of seconds ----------------------
  useEffect(() => {
    if (!booted || !auth.isAuthed) return;
    let busy = false;
    const tick = async () => {
      if (busy || document.hidden || pending.current > 0) return;
      busy = true;
      try {
        const r = await api(`/api/state?since=${revisionRef.current}`);
        if (r.status === 401) authRef.current.markExpired();
        else if (r.ok && !r.data?.unchanged && pending.current === 0 && Array.isArray(r.data?.options)) adopt(r.data);
      } catch {
        /* offline: try again next tick */
      } finally {
        busy = false;
      }
    };
    const id = setInterval(() => void tick(), POLL_MS);
    const wake = () => {
      if (!document.hidden) void tick();
    };
    document.addEventListener('visibilitychange', wake);
    window.addEventListener('online', wake);
    window.addEventListener('focus', wake);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', wake);
      window.removeEventListener('online', wake);
      window.removeEventListener('focus', wake);
    };
  }, [booted, auth.isAuthed, adopt]);

  useEffect(() => {
    const timers = reminderTimers.current;
    return () => timers.forEach((t) => clearTimeout(t));
  }, []);

  // ---- board actions: apply locally (when safe), send to the server, adopt its answer -----------------
  const act = useCallback(async (path: string, body: unknown, failText: string, optimistic?: () => void): Promise<ApiResult | null> => {
    optimistic?.();
    pending.current++;
    try {
      const r = await api(path, { body: body ?? {} });
      if (r.status === 401) {
        authRef.current.markExpired();
      } else if (r.ok && r.data?.state) {
        adopt(r.data.state);
      } else if (!r.ok) {
        toast(errorMessage(r, failText));
        await syncNow(); // show what the board really looks like
      }
      return r;
    } catch {
      toast('Không kết nối được máy chủ');
      await syncNow();
      return null;
    } finally {
      pending.current--;
    }
  }, [adopt, syncNow, toast]);

  const cloneOptions = (): QueueOption[] => structuredClone(ref.current.options);

  const prepareGuestFor = useCallback((idx: number, time: string): ActiveGuest => {
    const { options } = ref.current;
    const o = options[idx];
    const r = o.slots[time];
    const minutes = roundsAhead(options, idx, time, Date.now());
    return { number: r.number, name: r.name, room: o.room, label: o.label, time, minutes, waitUntil: Date.now() + minutes * 60000 };
  }, []);

  const createBooking = useCallback<QueueValue['createBooking']>(async ({ idx, time, rounds, name }) => {
    const options = ref.current.options;
    const o = options[idx];
    const start = TIMES.indexOf(time);
    for (let k = 0; k < rounds; k++) {
      const t = TIMES[start + k * 2];
      if (!t || !roomStartAvailable(options, o.room, t)) {
        toast('Hãy chọn giờ có đủ lượt trống liên tiếp trong phòng');
        return false;
      }
    }
    const guestName = name.trim() || 'Khách';
    // The server re-checks everything against the live board, so a slot taken on another device is refused.
    const r = await act('/api/board/bookings', { room: o.room, label: o.label, time, rounds, name: guestName }, 'Không đặt được lượt');
    if (!r?.ok) return false;
    const { number, count } = r.data as { number: number; count: number };
    const latest = ref.current.options;
    const oi = latest.findIndex((x) => x.room === o.room && x.label === o.label);
    const minutes = oi >= 0 ? roundsAhead(latest, oi, time, Date.now()) : 0;
    commit({ activeGuest: { number, name: guestName, room: o.room, label: o.label, time, minutes, waitUntil: Date.now() + minutes * 60000 } });
    toast(`${guestName} đã thêm · #${number}${count > 1 ? `–#${number + count - 1}` : ''}`);
    setModal({ type: 'qr', number, name: guestName, time });
    return true;
  }, [act, commit, toast]);

  const scheduleNextReminder = useCallback((room: string) => {
    const next = nextReadyInRoom(ref.current.options, room);
    if (!next) return;
    const number = next.round.number;
    clearTimeout(reminderTimers.current.get(number));
    reminderTimers.current.set(
      number,
      setTimeout(() => {
        reminderTimers.current.delete(number);
        const found = findRoundByNumber(ref.current.options, number);
        if (!found || found.round.status !== 'waiting' || !canStartRound(ref.current.options, found.idx, found.time)) return;
        setModal({ type: 'roundReminder', number });
      }, 120000),
    );
  }, []);

  const markRound = useCallback<QueueValue['markRound']>((idx, time, action) => {
    const r = ref.current.options[idx]?.slots[time];
    if (!r) return;
    const number = r.number;
    clearTimeout(reminderTimers.current.get(number));
    reminderTimers.current.delete(number);
    if (action === 'done') {
      const room = ref.current.options[idx].room;
      void act(`/api/board/rounds/${number}/finish`, {}, 'Không hoàn tất được lượt', () => {
        const options = cloneOptions();
        options[idx].slots[time].status = 'done';
        commit({ options });
      });
      setModal(null);
      toast('Lượt đã hoàn tất · vẫn hiển thị trên lịch');
      scheduleNextReminder(room);
    } else {
      void act(`/api/board/rounds/${number}/start`, {}, 'Không bắt đầu được lượt', () => {
        const options = cloneOptions();
        options[idx].slots[time].status = 'on air';
        options[idx].slots[time].startedAt = Date.now();
        commit({ options });
      });
      setModal({ type: 'round', idx, time });
    }
  }, [act, commit, scheduleNextReminder, toast]);

  const expireRound = useCallback((idx: number, time: string) => {
    const r = ref.current.options[idx]?.slots[time];
    if (!r || r.status !== 'on air') return;
    void act(`/api/board/rounds/${r.number}/expire`, {}, 'Không cập nhật được lượt', () => {
      const options = cloneOptions();
      options[idx].slots[time].status = 'remind';
      commit({ options });
    });
  }, [act, commit]);

  const moveRound = useCallback<QueueValue['moveRound']>(async (idx, oldTime, newTime, opts) => {
    const options = ref.current.options;
    const o = options[idx];
    const r = o?.slots[oldTime];
    const manager = !!opts?.manager;
    const ok = !!r && r.status === 'waiting' && !!newTime && (manager ? !o.slots[newTime] : roomStartAvailable(options, o.room, newTime, r));
    if (!ok) {
      toast(manager ? 'Không thể đổi lượt này sang giờ đã có trong lựa chọn' : 'Khung giờ này không còn trống');
      return false;
    }
    const res = await act(`/api/board/rounds/${r.number}/move`, { time: newTime, override: manager }, 'Khung giờ này không còn trống');
    if (!res?.ok) return false;
    if (ref.current.activeGuest.number === r.number) commit({ activeGuest: { ...ref.current.activeGuest, time: newTime } });
    setModal(null);
    toast(manager ? `Quản lý đã ghi đè giờ lượt #${r.number}` : `Khách số ${r.number} đã đổi sang ${newTime}`);
    return true;
  }, [act, commit, toast]);

  const shiftAction = useCallback<QueueValue['shiftAction']>(async (name, action) => {
    const n = name.trim();
    if (!n) {
      toast('Vui lòng nhập tên trước');
      return false;
    }
    const at = new Date().toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' });
    const r = await act('/api/attendance', { name: n, action, at }, 'Không lưu được lịch sử chấm công');
    if (!r?.ok) return false;
    toast(action === 'in' ? `${n} đã vào ca · GMT+7` : `${n} đã tan ca`);
    setModal(null);
    return true;
  }, [act, toast]);

  const value = useMemo<QueueValue>(
    () => ({
      ...state,
      booted,
      view,
      setView,
      modal,
      openModal,
      closeModal,
      toast,
      commit,
      syncNow,
      cleaning,
      setCleaning,
      createBooking,
      markRound,
      expireRound,
      moveRound,
      shiftAction,
      prepareGuestFor,
    }),
    [state, booted, view, modal, openModal, closeModal, toast, commit, syncNow, cleaning, createBooking, markRound, expireRound, moveRound, shiftAction, prepareGuestFor],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useQueue(): QueueValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useQueue must be used inside QueueProvider');
  return v;
}
