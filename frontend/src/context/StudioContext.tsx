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
  NavSection,
  OperatingDay,
  StudioRoom,
  StudioSettings,
  TaskBoardPayload,
  TaskChecklistItem,
  TaskTag,
} from '@/lib/types';
import { useAuth } from './AuthContext';

export interface RoomInput {
  name: string;
  description?: string;
  backdropTheme?: string;
  defaultDurationMinutes?: number;
  fixedDuration?: boolean;
  displayOrder?: number;
  changeoverMinutes?: number;
  maxFixedPerHour?: number;
}

export interface CreateTaskPayload {
  title: string;
  tagId?: number | null;
  assignedAccountId?: number | null;
  dueTime?: string | null;
  reminderEnabled?: boolean;
  reminderIntervalMinutes?: number | null;
  checklist?: string[];
}

export interface UpdateTaskPayload {
  title?: string;
  tagId?: number | null;
  assignedAccountId?: number | null;
  dueTime?: string | null;
  reminderEnabled?: boolean;
  reminderIntervalMinutes?: number | null;
  checklist?: TaskChecklistItem[];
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
  taskBoard: TaskBoardPayload | null;
  taskBusy: boolean;
  connectionStatus: 'online' | 'offline';
  activeSection: NavSection;
  setActiveSection: (section: NavSection) => void;
  adminTab: AdminTab;
  setAdminTab: (tab: AdminTab) => void;
  quickSetupSkipped: boolean;
  skipQuickSetup: () => void;
  resumeQuickSetup: () => void;
  refreshStudio: () => Promise<void>;
  refreshTasks: () => Promise<void>;
  createTask: (payload: CreateTaskPayload) => Promise<StudioActionResult<TaskBoardPayload>>;
  updateTask: (id: number, payload: UpdateTaskPayload) => Promise<StudioActionResult<TaskBoardPayload>>;
  deleteTask: (id: number) => Promise<StudioActionResult<TaskBoardPayload>>;
  addTaskChecklistItem: (
    taskId: number,
    label: string,
  ) => Promise<StudioActionResult<TaskBoardPayload>>;
  removeTaskChecklistItem: (
    taskId: number,
    itemId: string,
  ) => Promise<StudioActionResult<TaskBoardPayload>>;
  toggleTaskChecklistItem: (
    taskId: number,
    itemId: string,
    checked?: boolean,
  ) => Promise<StudioActionResult<TaskBoardPayload>>;
  completeTask: (taskId: number) => Promise<StudioActionResult<TaskBoardPayload>>;
  snoozeTask: (taskId: number) => Promise<StudioActionResult<TaskBoardPayload>>;
  reopenTask: (taskId: number) => Promise<StudioActionResult<TaskBoardPayload>>;
  createTaskTag: (payload: { name: string; color: string }) => Promise<StudioActionResult<TaskTag>>;
  updateTaskTag: (
    id: number,
    payload: { name?: string; color?: string },
  ) => Promise<StudioActionResult<TaskTag>>;
  deleteTaskTag: (id: number) => Promise<StudioActionResult>;
  updateStudioSettings: (payload: {
    name?: string;
    defaultOpenTime?: string;
    defaultCloseTime?: string;
    arrivalWindowMinutes?: number;
    callTimeoutMinutes?: number;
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

function adminTabFromPathname(pathname: string | null, isAdmin: boolean, isOwnerAdmin: boolean): AdminTab {
  if (!isAdmin) return 'guest-preview';
  if (!pathname) return 'rooms-hours';
  if (pathname === '/admin/online-booking') return 'online-booking';
  if (pathname === '/admin/listing' || pathname.startsWith('/admin/listing/')) {
    return isOwnerAdmin ? 'listing' : 'rooms-hours';
  }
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
  const [taskBoard, setTaskBoard] = useState<TaskBoardPayload | null>(null);
  const [taskBusy, setTaskBusy] = useState(false);
  const [connectionStatus, setConnectionStatus] = useState<'online' | 'offline'>('online');
  const [quickSetupSkipped, setQuickSetupSkipped] = useState(false);

  const studioId = auth.studio?.id;
  const activeSection = useMemo(() => sectionFromPathname(pathname), [pathname]);
  const adminTab = useMemo(
    () => adminTabFromPathname(pathname, auth.isAdmin, auth.isOwnerAdmin),
    [pathname, auth.isAdmin, auth.isOwnerAdmin],
  );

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
    if (!auth.isAuthed || auth.isPlatformAdmin) {
      setReady(false);
      setRooms([]);
      setOperatingDay(null);
      setSettings(null);
      setTaskBoard(null);
      setTaskBusy(false);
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

  const refreshTasks = useCallback(async () => {
    if (!authRef.current.isAuthed || authRef.current.isPlatformAdmin) return;
    try {
      const r = await api('/api/task');
      if (r.status === 401) {
        authRef.current.markExpired();
        return;
      }
      if (r.ok && r.data && Array.isArray(r.data.tasks)) {
        setTaskBoard(r.data as TaskBoardPayload);
      }
    } catch {
      /* ignore transient/unmocked task poll errors */
    }
  }, []);

  const refreshStudio = useCallback(async () => {
    if (!authRef.current.isAuthed || authRef.current.isPlatformAdmin) return;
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
      void refreshTasks();
    } catch {
      setConnectionStatus('offline');
    } finally {
      setReady(true);
    }
  }, [refreshTasks]);

  useEffect(() => {
    if (!auth.isAuthed || auth.isPlatformAdmin) return;
    void refreshStudio();
  }, [auth.isAuthed, auth.isPlatformAdmin, studioId, refreshStudio]);

  // Gentle shared Studio Task polling (15s + focus/visibility)
  useEffect(() => {
    if (!auth.isAuthed || auth.isPlatformAdmin) return;
    const tick = () => {
      if (!document.hidden) void refreshTasks();
    };
    const id = window.setInterval(tick, 15_000);
    window.addEventListener('focus', tick);
    document.addEventListener('visibilitychange', tick);
    return () => {
      window.clearInterval(id);
      window.removeEventListener('focus', tick);
      document.removeEventListener('visibilitychange', tick);
    };
  }, [auth.isAuthed, studioId, refreshTasks]);

  const mutateTaskBoard = useCallback(
    async (
      path: string,
      opts: { method: 'POST' | 'PATCH' | 'DELETE'; body?: unknown },
    ): Promise<StudioActionResult<TaskBoardPayload>> => {
      setTaskBusy(true);
      try {
        const r = await api(path, opts);
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r) };
        }
        const next = r.data as TaskBoardPayload;
        if (next && Array.isArray(next.tasks)) {
          setTaskBoard(next);
        }
        return { ok: true, data: next };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      } finally {
        setTaskBusy(false);
      }
    },
    [],
  );

  const createTask = useCallback<StudioValue['createTask']>(
    (payload) => mutateTaskBoard('/api/task', { method: 'POST', body: payload }),
    [mutateTaskBoard],
  );

  const updateTask = useCallback<StudioValue['updateTask']>(
    (id, payload) => mutateTaskBoard(`/api/task/${id}`, { method: 'PATCH', body: payload }),
    [mutateTaskBoard],
  );

  const deleteTask = useCallback<StudioValue['deleteTask']>(
    (id) => mutateTaskBoard(`/api/task/${id}`, { method: 'DELETE' }),
    [mutateTaskBoard],
  );

  const addTaskChecklistItem = useCallback<StudioValue['addTaskChecklistItem']>(
    (taskId, label) =>
      mutateTaskBoard(`/api/task/${taskId}/items`, { method: 'POST', body: { label } }),
    [mutateTaskBoard],
  );

  const removeTaskChecklistItem = useCallback<StudioValue['removeTaskChecklistItem']>(
    (taskId, itemId) =>
      mutateTaskBoard(`/api/task/${taskId}/items/${encodeURIComponent(itemId)}`, {
        method: 'DELETE',
      }),
    [mutateTaskBoard],
  );

  const toggleTaskChecklistItem = useCallback<StudioValue['toggleTaskChecklistItem']>(
    async (taskId, itemId, checked) => {
      let snapshot: TaskBoardPayload | null = null;
      setTaskBoard((prev) => {
        if (!prev) return prev;
        snapshot = prev;
        return {
          ...prev,
          tasks: prev.tasks.map((task) => {
            if (task.id !== taskId) return task;
            const nextList = task.checklist.map((item) =>
              item.id === itemId
                ? { ...item, checked: checked === undefined ? !item.checked : checked }
                : item,
            );
            return {
              ...task,
              checklist: nextList,
              completedItemsCount: nextList.filter((i) => i.checked).length,
            };
          }),
        };
      });
      const res = await mutateTaskBoard(
        `/api/task/${taskId}/items/${encodeURIComponent(itemId)}`,
        {
          method: 'PATCH',
          body: checked === undefined ? {} : { checked },
        },
      );
      if (!res.ok && snapshot) {
        setTaskBoard(snapshot);
      }
      return res;
    },
    [mutateTaskBoard],
  );

  const completeTask = useCallback<StudioValue['completeTask']>(
    (taskId) => mutateTaskBoard(`/api/task/${taskId}/complete`, { method: 'POST', body: {} }),
    [mutateTaskBoard],
  );

  const snoozeTask = useCallback<StudioValue['snoozeTask']>(
    (taskId) => mutateTaskBoard(`/api/task/${taskId}/snooze`, { method: 'POST', body: {} }),
    [mutateTaskBoard],
  );

  const reopenTask = useCallback<StudioValue['reopenTask']>(
    (taskId) => mutateTaskBoard(`/api/task/${taskId}/reopen`, { method: 'POST', body: {} }),
    [mutateTaskBoard],
  );

  const createTaskTag = useCallback<StudioValue['createTaskTag']>(
    async (payload) => {
      setTaskBusy(true);
      try {
        const r = await api('/api/task/tags', { method: 'POST', body: payload });
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) return { ok: false, error: translateApiError(r) };
        await refreshTasks();
        return { ok: true, data: r.data as TaskTag };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      } finally {
        setTaskBusy(false);
      }
    },
    [refreshTasks],
  );

  const updateTaskTag = useCallback<StudioValue['updateTaskTag']>(
    async (id, payload) => {
      setTaskBusy(true);
      try {
        const r = await api(`/api/task/tags/${id}`, { method: 'PATCH', body: payload });
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) return { ok: false, error: translateApiError(r) };
        await refreshTasks();
        return { ok: true, data: r.data as TaskTag };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      } finally {
        setTaskBusy(false);
      }
    },
    [refreshTasks],
  );

  const deleteTaskTag = useCallback<StudioValue['deleteTaskTag']>(
    async (id) => {
      setTaskBusy(true);
      try {
        const r = await api(`/api/task/tags/${id}`, { method: 'DELETE' });
        if (r.status === 401) {
          authRef.current.markExpired();
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) return { ok: false, error: translateApiError(r) };
        await refreshTasks();
        return { ok: true };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      } finally {
        setTaskBusy(false);
      }
    },
    [refreshTasks],
  );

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
        await Promise.all([authRef.current.refresh(), refreshStudio(), refreshTasks()]);
        return { ok: true, data: updated };
      } catch {
        setConnectionStatus('offline');
        return { ok: false, error: translateApiError({ data: { code: 'NETWORK_ERROR' } }) };
      }
    },
    [refreshStudio, refreshTasks],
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
      setRooms((prev) =>
        [...prev, created].sort((a, b) => a.displayOrder - b.displayOrder || a.id - b.id),
      );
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
      taskBoard,
      taskBusy,
      connectionStatus,
      activeSection,
      setActiveSection,
      adminTab,
      setAdminTab,
      quickSetupSkipped,
      skipQuickSetup,
      resumeQuickSetup,
      refreshStudio,
      refreshTasks,
      createTask,
      updateTask,
      deleteTask,
      addTaskChecklistItem,
      removeTaskChecklistItem,
      toggleTaskChecklistItem,
      completeTask,
      snoozeTask,
      reopenTask,
      createTaskTag,
      updateTaskTag,
      deleteTaskTag,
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
      taskBoard,
      taskBusy,
      connectionStatus,
      activeSection,
      setActiveSection,
      adminTab,
      setAdminTab,
      quickSetupSkipped,
      skipQuickSetup,
      resumeQuickSetup,
      refreshStudio,
      refreshTasks,
      createTask,
      updateTask,
      deleteTask,
      addTaskChecklistItem,
      removeTaskChecklistItem,
      toggleTaskChecklistItem,
      completeTask,
      snoozeTask,
      reopenTask,
      createTaskTag,
      updateTaskTag,
      deleteTaskTag,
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
