'use client';

import { Button } from 'antd';
import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
  type PointerEvent,
} from 'react';
import { useTranslation } from 'react-i18next';
import { snapStart, type TimeBlock } from '@/lib/duration';
import {
  buildFiveMinSlots,
  minutesToHHmm,
  nowHHmmFromServer,
  nowMinutesFromServer,
  sessionCountdown,
  timeMinutes,
} from '@/lib/time';
import type { BoardBooking, BoardHold, BoardSession, SessionStatus, StudioRoom } from '@/lib/types';
import { SESSION_STATUS_META } from './SessionDetailModal';

const STICKY_COL_PX = 168;
const MOBILE_STICKY_COL_PX = 104;
/** One grid column is one minute, so a Session sits at its exact time. Labels stay every 5 minutes. */
const MINUTE_PX = 19.2;
const MOBILE_MINUTE_PX = 14.5;
const LABEL_STEP = 5;
/** Free time shorter than this cannot fit any Session. */
const MIN_BOOKABLE_MINUTES = 5;
/** Narrowest free button: 3 minutes keeps the touch target above 44px. */
const MIN_BUTTON_MINUTES = 3;
const DRAG_THRESHOLD_PX = 5;

const TIMELINE_STATUS_META: Record<SessionStatus, { key: string; icon: string; cls: string }> = {
  WAITING: { key: 'waiting', icon: '◷', cls: 'timeline-session--waiting' },
  ON_AIR: { key: 'onAir', icon: '●', cls: 'timeline-session--on-air' },
  REMIND: { key: 'remind', icon: '▲', cls: 'timeline-session--remind' },
  DONE: { key: 'done', icon: '✓', cls: 'timeline-session--done' },
  CANCELED: { key: 'canceled', icon: '✕', cls: 'timeline-session--canceled' },
  NO_SHOW: { key: 'noShow', icon: '⊘', cls: 'timeline-session--no-show' },
};

interface QueueTimelineProps {
  rooms: StudioRoom[];
  sessions: BoardSession[];
  holds: BoardHold[];
  bookings: Map<number, BoardBooking>;
  bookingSessionCounts: Map<number, number>;
  openTime: string;
  closeTime: string;
  clockOffsetMs: number;
  onSelectFreeSlot: (roomId: number, scheduledStart: string) => void;
  onSelectSession: (session: BoardSession) => void;
  onMoveSession: (session: BoardSession, roomId: number, scheduledStart: string) => void;
}

type RowCell =
  | { kind: 'free'; colIndex: number; span: number; time: string }
  | { kind: 'hold'; colIndex: number; span: number; hold: BoardHold }
  | { kind: 'session'; colIndex: number; span: number; session: BoardSession };

interface TimelineLaneRow {
  key: string;
  room: StudioRoom;
  laneIndex: number;
  laneCount: number;
  cells: RowCell[];
}

interface DragState {
  session: BoardSession;
  roomId: number;
  start: number;
}

/**
 * Splits free time into buttons that end on the 5-minute labels. A Session that ends at 10:07 leaves a button
 * starting at 10:07, so the next Booking can follow it directly.
 */
function freeCells(from: number, to: number, openMin: number): RowCell[] {
  if (to - from < MIN_BOOKABLE_MINUTES) return [];
  const starts: number[] = [];
  let at = from;
  while (at < to) {
    starts.push(at);
    let next = (Math.floor(at / LABEL_STEP) + 1) * LABEL_STEP;
    if (next - at < MIN_BUTTON_MINUTES) next += LABEL_STEP;
    if (to - next < MIN_BUTTON_MINUTES) next = to;
    at = next;
  }
  return starts.map((start, i) => ({
    kind: 'free',
    colIndex: start - openMin,
    span: (starts[i + 1] ?? to) - start,
    time: minutesToHHmm(start),
  }));
}

export function QueueTimeline({
  rooms,
  sessions,
  holds,
  bookings,
  bookingSessionCounts,
  openTime,
  closeTime,
  clockOffsetMs,
  onSelectFreeSlot,
  onSelectSession,
  onMoveSession,
}: QueueTimelineProps) {
  const { t } = useTranslation(['queue']);
  const scrollRef = useRef<HTMLDivElement>(null);
  const autoScrolledRef = useRef(false);

  const [compactViewport, setCompactViewport] = useState(false);
  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return;
    const mq = window.matchMedia('(max-width: 767px)');
    const update = () => setCompactViewport(mq.matches);
    update();
    mq.addEventListener?.('change', update);
    return () => mq.removeEventListener?.('change', update);
  }, []);

  const stickyColPx = compactViewport ? MOBILE_STICKY_COL_PX : STICKY_COL_PX;
  const minutePx = compactViewport ? MOBILE_MINUTE_PX : MINUTE_PX;

  const [nowMinutes, setNowMinutes] = useState<number>(() => nowMinutesFromServer(clockOffsetMs));
  const [nowLabelTime, setNowLabelTime] = useState<string>(() => nowHHmmFromServer(clockOffsetMs));

  const hasLiveSession = useMemo(
    () => sessions.some((s) => s.status === 'ON_AIR' || s.status === 'REMIND'),
    [sessions],
  );
  const [tickNow, setTickNow] = useState<number>(() => Date.now());

  useEffect(() => {
    const refreshNow = () => {
      setNowMinutes(nowMinutesFromServer(clockOffsetMs));
      setNowLabelTime(nowHHmmFromServer(clockOffsetMs));
    };
    refreshNow();
    const id = setInterval(refreshNow, 15_000);
    return () => clearInterval(id);
  }, [clockOffsetMs]);

  useEffect(() => {
    if (!hasLiveSession) return;
    setTickNow(Date.now());
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [hasLiveSession]);

  const slots = useMemo(() => buildFiveMinSlots(openTime, closeTime), [openTime, closeTime]);
  const openMin = useMemo(() => timeMinutes(openTime), [openTime]);
  const closeMin = useMemo(() => timeMinutes(closeTime), [closeTime]);

  const totalMinutes = Math.max(0, closeMin - openMin);

  const nowInRange = nowMinutes >= openMin && nowMinutes <= closeMin;
  const nowLeftPx = useMemo(() => {
    if (!nowInRange) return null;
    return stickyColPx + (nowMinutes - openMin) * minutePx;
  }, [nowInRange, nowMinutes, openMin, stickyColPx, minutePx]);

  const scrollToNow = useCallback(
    (smooth: boolean) => {
      const el = scrollRef.current;
      if (!el || nowLeftPx === null) return;
      const reducedMotion =
        typeof window !== 'undefined' &&
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      const target = Math.max(0, nowLeftPx - stickyColPx - Math.max(48, el.clientWidth * 0.22));
      el.scrollTo({ left: target, behavior: smooth && !reducedMotion ? 'smooth' : 'auto' });
    },
    [nowLeftPx, stickyColPx],
  );

  // Auto-scroll to GMT+7 "Now" line once on initial board load
  useEffect(() => {
    if (autoScrolledRef.current || nowLeftPx === null || slots.length === 0) return;
    autoScrolledRef.current = true;
    scrollToNow(false);
  }, [nowLeftPx, slots.length, scrollToNow]);

  // Pack sessions into 1+ lanes per active Room so Admin-overridden overlaps always remain visible
  const laneRows = useMemo<TimelineLaneRow[]>(() => {
    const out: TimelineLaneRow[] = [];
    for (const room of rooms) {
      const visibleSessions = sessions
        .filter((s) => s.roomId === room.id && s.status !== 'CANCELED' && s.status !== 'NO_SHOW')
        .sort((a, b) => {
          const diff = timeMinutes(a.scheduledStart) - timeMinutes(b.scheduledStart);
          if (diff !== 0) return diff;
          const aActive = a.status !== 'DONE' ? 0 : 1;
          const bActive = b.status !== 'DONE' ? 0 : 1;
          if (aActive !== bActive) return aActive - bActive;
          return a.id - b.id;
        });

      const lanes: BoardSession[][] = [];
      for (const s of visibleSessions) {
        const rawStart = timeMinutes(s.scheduledStart);
        // Clamp any Live Queue session whose estimated start predates openTime so it always renders visibly
        const sStart =
          rawStart + s.durationMinutes <= openMin
            ? openMin
            : rawStart >= closeMin
              ? Math.max(openMin, closeMin - s.durationMinutes)
              : rawStart;
        let placed = false;
        for (const lane of lanes) {
          const last = lane[lane.length - 1];
          const lastRaw = timeMinutes(last.scheduledStart);
          const lastStart =
            lastRaw + last.durationMinutes <= openMin
              ? openMin
              : lastRaw >= closeMin
                ? Math.max(openMin, closeMin - last.durationMinutes)
                : lastRaw;
          const lastEnd = lastStart + last.durationMinutes;
          if (sStart >= lastEnd) {
            lane.push(s);
            placed = true;
            break;
          }
        }
        if (!placed) {
          lanes.push([s]);
        }
      }
      if (lanes.length === 0) {
        lanes.push([]);
      }

      lanes.forEach((laneSessions, laneIndex) => {
        const cells: RowCell[] = [];
        const taken: (TimeBlock & { session?: BoardSession; hold?: BoardHold })[] = laneSessions.map(
          (session) => {
            const rawStart = timeMinutes(session.scheduledStart);
            const clampedStart =
              rawStart + session.durationMinutes <= openMin
                ? openMin
                : rawStart >= closeMin
                  ? Math.max(openMin, closeMin - session.durationMinutes)
                  : rawStart;
            return { start: clampedStart, end: clampedStart + session.durationMinutes, session };
          },
        );
        if (laneIndex === 0) {
          for (const hold of holds) {
            if (hold.roomId !== room.id) continue;
            const start = timeMinutes(hold.scheduledStart);
            taken.push({ start, end: start + hold.durationMinutes, hold });
          }
        }
        taken.sort((a, b) => a.start - b.start);

        let cursor = openMin;
        for (const block of taken) {
          const start = Math.max(openMin, block.start);
          const end = Math.min(closeMin, block.end);
          if (end <= start) continue;
          if (laneIndex === 0) cells.push(...freeCells(cursor, start, openMin));
          const position = { colIndex: start - openMin, span: end - start };
          if (block.session) cells.push({ kind: 'session', ...position, session: block.session });
          else if (block.hold) cells.push({ kind: 'hold', ...position, hold: block.hold });
          cursor = Math.max(cursor, end);
        }
        if (laneIndex === 0) cells.push(...freeCells(cursor, closeMin, openMin));
        out.push({
          key: `${room.id}-lane-${laneIndex}`,
          room,
          laneIndex,
          laneCount: lanes.length,
          cells,
        });
      });
    }
    return out;
  }, [rooms, sessions, holds, openMin, closeMin]);

  const terminatedSessions = useMemo(
    () =>
      sessions
        .filter((s) => s.status === 'CANCELED' || s.status === 'NO_SHOW')
        .sort((a, b) => timeMinutes(a.scheduledStart) - timeMinutes(b.scheduledStart) || a.id - b.id),
    [sessions],
  );

  // ---- Drag a waiting Session to any minute, in its own Room or another one ----
  const [drag, setDrag] = useState<DragState | null>(null);
  const pressRef = useRef<{ x: number; scrollLeft: number; session: BoardSession } | null>(null);
  const suppressClickRef = useRef(false);

  const handlePointerDown = (e: PointerEvent<HTMLButtonElement>, session: BoardSession) => {
    suppressClickRef.current = false;
    // Touch scrolls the timeline instead; touch users move a Session from its detail dialog.
    if (e.pointerType === 'touch' || e.button !== 0) return;
    pressRef.current = { x: e.clientX, scrollLeft: scrollRef.current?.scrollLeft ?? 0, session };
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handlePointerMove = (e: PointerEvent<HTMLButtonElement>) => {
    const press = pressRef.current;
    const scroller = scrollRef.current;
    if (!press || !scroller) return;

    const rows = Array.from(scroller.querySelectorAll<HTMLElement>('[data-room-id]'));
    const row = rows.find((el) => {
      const box = el.getBoundingClientRect();
      return e.clientY >= box.top && e.clientY < box.bottom;
    });
    const { session } = press;
    const roomId = row ? Number(row.dataset.roomId) : (drag?.roomId ?? session.roomId);
    if (!drag && Math.abs(e.clientX - press.x) < DRAG_THRESHOLD_PX && roomId === session.roomId) {
      return;
    }

    const view = scroller.getBoundingClientRect();
    if (e.clientX > view.right - 40) scroller.scrollLeft += 16;
    else if (e.clientX < view.left + stickyColPx + 40) scroller.scrollLeft -= 16;

    const movedPx = e.clientX - press.x + scroller.scrollLeft - press.scrollLeft;
    const rawStart = timeMinutes(session.scheduledStart) + Math.round(movedPx / minutePx);
    const neighbours: TimeBlock[] = [
      ...sessions.filter(
        (s) =>
          s.id !== session.id &&
          (s.status === 'WAITING' || s.status === 'ON_AIR' || s.status === 'REMIND'),
      ),
      ...holds,
    ]
      .filter((b) => b.roomId === roomId)
      .map((b) => {
        const start = timeMinutes(b.scheduledStart);
        return { start, end: start + b.durationMinutes };
      });
    const snapped = snapStart(rawStart, session.durationMinutes, neighbours);
    const start = Math.max(openMin, Math.min(closeMin - session.durationMinutes, snapped));
    suppressClickRef.current = true;
    setDrag({ session, roomId, start });
  };

  const cancelDrag = useCallback(() => {
    pressRef.current = null;
    setDrag(null);
  }, []);

  const handlePointerUp = () => {
    const dropped = drag;
    cancelDrag();
    // The click that ends a drag comes right after this event; later clicks and key presses must work.
    setTimeout(() => {
      suppressClickRef.current = false;
    }, 0);
    if (!dropped) return;
    const start = minutesToHHmm(dropped.start);
    if (dropped.roomId === dropped.session.roomId && start === dropped.session.scheduledStart) return;
    onMoveSession(dropped.session, dropped.roomId, start);
  };

  const isDragging = drag !== null;
  useEffect(() => {
    if (!isDragging) return;
    const onEscape = (e: globalThis.KeyboardEvent) => {
      if (e.key === 'Escape') cancelDrag();
    };
    window.addEventListener('keydown', onEscape);
    return () => window.removeEventListener('keydown', onEscape);
  }, [isDragging, cancelDrag]);

  const handleGridKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null;
    if (!target || target.tagName !== 'BUTTON') return;
    const rowAttr = target.dataset.rowIdx;
    const colAttr = target.dataset.colIdx;
    if (rowAttr === undefined || colAttr === undefined) return;

    const rowIdx = Number(rowAttr);
    const colIdx = Number(colAttr);
    const container = scrollRef.current;
    if (!container) return;

    const focusCell = (targetRow: number, preferCol: number, direction: 1 | -1 | 0) => {
      const rowButtons = Array.from(
        container.querySelectorAll<HTMLButtonElement>(`button[data-row-idx="${targetRow}"]`),
      );
      if (rowButtons.length === 0) return;

      if (direction === 0) {
        let best = rowButtons[0];
        let bestDist = Infinity;
        for (const btn of rowButtons) {
          const c = Number(btn.dataset.colIdx ?? 0);
          const d = Math.abs(c - preferCol);
          if (d < bestDist) {
            bestDist = d;
            best = btn;
          }
        }
        best.focus();
        return;
      }

      const currentPos = rowButtons.indexOf(target as HTMLButtonElement);
      if (currentPos < 0) return;
      const nextPos = Math.max(0, Math.min(rowButtons.length - 1, currentPos + direction));
      rowButtons[nextPos]?.focus();
    };

    if (e.key === 'ArrowRight') {
      e.preventDefault();
      focusCell(rowIdx, colIdx, 1);
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      focusCell(rowIdx, colIdx, -1);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      focusCell(Math.min(laneRows.length - 1, rowIdx + 1), colIdx, 0);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      focusCell(Math.max(0, rowIdx - 1), colIdx, 0);
    } else if (e.key === 'Home') {
      e.preventDefault();
      const first = container.querySelector<HTMLButtonElement>(`button[data-row-idx="${rowIdx}"]`);
      first?.focus();
    } else if (e.key === 'End') {
      e.preventDefault();
      const all = container.querySelectorAll<HTMLButtonElement>(`button[data-row-idx="${rowIdx}"]`);
      all[all.length - 1]?.focus();
    }
  };

  const gridTemplateColumns = `${stickyColPx}px repeat(${totalMinutes}, ${minutePx}px)`;
  const totalWidthPx = stickyColPx + totalMinutes * minutePx;

  return (
    <section className="card timeline-card" aria-labelledby="timeline-heading">
      <div className="cardhead timeline-card-head">
        <div>
          <h2 id="timeline-heading">{t('queue:timeline.title')}</h2>
          <div className="sub">{t('queue:timeline.subtitle')}</div>
        </div>
        <div className="timeline-toolbar">
          <div className="timeline-legend" aria-label={t('queue:timeline.legendAria')}>
            <span className="status-badge status-badge--waiting">
              <span aria-hidden="true">◷</span> {t('queue:statuses.waiting')}
            </span>
            <span className="status-badge status-badge--on-air">
              <span aria-hidden="true">●</span> {t('queue:statuses.onAir')}
            </span>
            <span className="status-badge status-badge--remind">
              <span aria-hidden="true">▲</span> {t('queue:statuses.remind')}
            </span>
            <span className="status-badge status-badge--done">
              <span aria-hidden="true">✓</span> {t('queue:statuses.done')}
            </span>
            <span className="status-badge status-badge--canceled">
              <span aria-hidden="true">✕</span> {t('queue:statuses.canceled')}
            </span>
            <span className="status-badge status-badge--no-show">
              <span aria-hidden="true">⊘</span> {t('queue:statuses.noShow')}
            </span>
          </div>
          {nowInRange ? (
            <Button className="touch-btn-sm" onClick={() => scrollToNow(true)}>
              {t('queue:actions.jumpToNow')} ({nowLabelTime})
            </Button>
          ) : null}
        </div>
      </div>

      <div
        className="timeline-scroller"
        ref={scrollRef}
        onKeyDown={handleGridKeyDown}
        role="region"
        aria-label={t('queue:timeline.title')}
      >
        <div className="timeline-canvas" style={{ width: `${totalWidthPx}px` }}>
          {nowLeftPx !== null ? (
            <div
              className="timeline-now-line"
              data-testid="timeline-now-line"
              style={{ left: `${nowLeftPx}px` }}
              aria-label={t('queue:timeline.nowLabel', { time: nowLabelTime })}
            >
              <span className="timeline-now-pill">
                {t('queue:timeline.nowLabel', { time: nowLabelTime })}
              </span>
            </div>
          ) : null}

          <div className="timeline-header-row" style={{ gridTemplateColumns }}>
            <div className="timeline-sticky-col timeline-header-sticky">
              {t('queue:timeline.roomColumn')}
            </div>
            {slots.map((slot, i) => {
              const mins = timeMinutes(slot);
              const isMajor = mins % 30 === 0;
              return (
                <div
                  key={slot}
                  className={`timeline-time-cell ${isMajor ? 'is-major' : ''}`}
                  style={{ gridColumn: `${i * LABEL_STEP + 2} / span ${LABEL_STEP}` }}
                >
                  {slot}
                </div>
              );
            })}
          </div>

          {laneRows.map(({ key, room, laneIndex, cells }, rowIdx) => (
            <div
              key={key}
              className={`timeline-room-row ${laneIndex > 0 ? 'timeline-room-row--overflow-lane' : ''}`}
              style={{ gridTemplateColumns }}
              data-room-id={room.id}
            >
              <div className="timeline-sticky-col timeline-room-label">
                {laneIndex === 0 ? (
                  <>
                    <strong>{room.name}</strong>
                    <small>{t('queue:rooms.duration', { minutes: room.defaultDurationMinutes })}</small>
                  </>
                ) : (
                  <small className="timeline-override-lane-label">
                    ↳ {t('queue:sessionDetail.overrideBadge')}
                  </small>
                )}
              </div>

              {cells.map((cell) => {
                if (cell.kind === 'free') {
                  const isPast = nowInRange && timeMinutes(cell.time) + cell.span <= nowMinutes;
                  return (
                    <button
                      key={`${room.id}-${cell.time}`}
                      type="button"
                      className={`timeline-slot-btn timeline-slot--free ${isPast ? 'is-past' : ''}`}
                      style={{ gridColumn: `${cell.colIndex + 2} / span ${cell.span}` }}
                      data-row-idx={rowIdx}
                      data-col-idx={cell.colIndex}
                      aria-label={t('queue:timeline.freeSlotAria', {
                        room: room.name,
                        time: cell.time,
                      })}
                      onClick={() => onSelectFreeSlot(room.id, cell.time)}
                    >
                      <span className="timeline-free-plus" aria-hidden="true">+</span>
                    </button>
                  );
                }

                if (cell.kind === 'hold') {
                  const { hold } = cell;
                  return (
                    <div
                      key={`hold-${hold.roomId}-${hold.scheduledStart}`}
                      className="timeline-hold"
                      style={{ gridColumn: `${cell.colIndex + 2} / span ${cell.span}` }}
                    >
                      <span>{t('queue:timeline.holdLabel')}</span>
                      <span className="timeline-session-sub">
                        {hold.scheduledStart}–
                        {minutesToHHmm(timeMinutes(hold.scheduledStart) + hold.durationMinutes)}
                      </span>
                    </div>
                  );
                }

                const s = cell.session;
                const booking = bookings.get(s.bookingId);
                const canDrag = s.status === 'WAITING';
                const meta = TIMELINE_STATUS_META[s.status] ?? TIMELINE_STATUS_META.WAITING;
                const totalInBooking = bookingSessionCounts.get(s.bookingId) ?? 1;
                const statusText = t(`queue:statuses.${meta.key}`);
                const liveCountdown =
                  s.status === 'ON_AIR' || s.status === 'REMIND'
                    ? sessionCountdown(s.startedAt, s.durationMinutes, clockOffsetMs, tickNow)
                    : null;

                return (
                  <button
                    key={`session-${s.id}`}
                    type="button"
                    className={`timeline-slot-btn timeline-session ${meta.cls} ${s.overrunWarning ? 'is-overrun' : ''} ${canDrag ? 'is-draggable' : ''} ${drag?.session.id === s.id ? 'is-dragging' : ''} ${booking?.unseen ? 'is-unseen' : ''}`}
                    style={{ gridColumn: `${cell.colIndex + 2} / span ${cell.span}` }}
                    data-row-idx={rowIdx}
                    data-col-idx={cell.colIndex}
                    data-testid={`timeline-session-${s.id}`}
                    data-status={s.status}
                    onPointerDown={canDrag ? (e) => handlePointerDown(e, s) : undefined}
                    onPointerMove={canDrag ? handlePointerMove : undefined}
                    onPointerUp={canDrag ? handlePointerUp : undefined}
                    onPointerCancel={canDrag ? cancelDrag : undefined}
                    onClick={() => {
                      if (suppressClickRef.current) {
                        suppressClickRef.current = false;
                        return;
                      }
                      onSelectSession(s);
                    }}
                  >
                    <span className="timeline-session-top">
                      <span className="timeline-session-icon" aria-hidden="true">
                        {meta.icon}
                      </span>
                      <span className="timeline-session-ticket">#{s.ticketNumber}</span>
                      {s.guestName ? (
                        <>
                          {' '}
                          <span className="timeline-session-guest">{s.guestName}</span>
                        </>
                      ) : null}
                      {s.overrunWarning ? (
                        <span className="timeline-overrun-chip">
                          ⚠ {t('queue:timers.overrunBadge')}
                        </span>
                      ) : null}
                      {s.overrideUsed ? (
                        <span className="timeline-override-chip">⚡</span>
                      ) : null}
                      {(booking?.type ?? s.bookingType) === 'LIVE' ? (
                        <span className="timeline-online-chip">{t('queue:bookingTypes.live')}</span>
                      ) : null}
                      {booking?.source === 'BOOKING_LINK' ? (
                        <span className="timeline-online-chip">{t('queue:online.chip')}</span>
                      ) : null}
                      {booking?.paymentStatus === 'TO_VERIFY' ? (
                        <span className="timeline-unpaid-chip">{t('queue:online.toVerifyChip')}</span>
                      ) : null}
                      {(s.shootCount ?? 1) > 1 ? (
                        <span className="timeline-chain-chip">×{s.shootCount}</span>
                      ) : null}
                      {totalInBooking > 1 ? (
                        <span className="timeline-chain-chip">
                          {s.sequenceOrder}/{totalInBooking}
                        </span>
                      ) : null}
                    </span>
                    <span className="timeline-session-sub">
                      {s.scheduledStart}–{s.scheduledEnd}
                      {liveCountdown
                        ? ` · ${
                            liveCountdown.isOverdue || s.status === 'REMIND'
                              ? t('queue:timers.overdueShort', { time: liveCountdown.formatted })
                              : t('queue:timers.remainingShort', { time: liveCountdown.formatted })
                          }`
                        : ` · ${statusText}`}
                      {s.themeName ? ` · ${s.themeName}` : ''}
                    </span>
                    <span className="sr-only">, {room.name}</span>
                  </button>
                );
              })}

              {drag && drag.roomId === room.id && laneIndex === 0 ? (
                <div
                  className="timeline-drop-preview"
                  style={{
                    gridColumn: `${drag.start - openMin + 2} / span ${drag.session.durationMinutes}`,
                  }}
                >
                  {minutesToHHmm(drag.start)}–
                  {minutesToHHmm(drag.start + drag.session.durationMinutes)}
                </div>
              ) : null}
            </div>
          ))}
        </div>
      </div>

      {terminatedSessions.length > 0 ? (
        <div className="timeline-history-strip" data-testid="terminated-sessions-strip">
          <div className="timeline-history-heading">
            {t('queue:historyStrip.title', { count: terminatedSessions.length })}
          </div>
          <div className="timeline-history-pills">
            {terminatedSessions.map((s) => {
              const meta = SESSION_STATUS_META[s.status] ?? SESSION_STATUS_META.CANCELED;
              const statusLabel = t(`queue:statuses.${meta.key}`);
              return (
                <button
                  key={s.id}
                  type="button"
                  className="timeline-history-btn"
                  onClick={() => onSelectSession(s)}
                >
                  <span className={`status-badge ${meta.cls}`}>
                    <span aria-hidden="true">{meta.icon}</span> {statusLabel}
                  </span>
                  <span>
                    #{s.ticketNumber} {s.guestName} · {s.roomName} ({s.scheduledStart})
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      ) : null}

      <div className="timeline-foot-hint">{t('queue:timeline.keyboardHint')}</div>
    </section>
  );
}
