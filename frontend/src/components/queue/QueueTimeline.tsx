'use client';

import { Button } from 'antd';
import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
} from 'react';
import { useTranslation } from 'react-i18next';
import {
  buildFiveMinSlots,
  nowHHmmFromServer,
  nowMinutesFromServer,
  timeMinutes,
} from '@/lib/time';
import type { BoardSession, SessionStatus, StudioRoom } from '@/lib/types';

const STICKY_COL_PX = 168;
const SLOT_WIDTH_PX = 52;

const STATUS_META: Record<SessionStatus, { key: string; icon: string; cls: string }> = {
  WAITING: { key: 'waiting', icon: '◷', cls: 'timeline-session--waiting' },
  ON_AIR: { key: 'onAir', icon: '●', cls: 'timeline-session--on-air' },
  REMIND: { key: 'remind', icon: '▲', cls: 'timeline-session--remind' },
  DONE: { key: 'done', icon: '✓', cls: 'timeline-session--done' },
  CANCELED: { key: 'canceled', icon: '✕', cls: 'timeline-session--done' },
  NO_SHOW: { key: 'noShow', icon: '⊘', cls: 'timeline-session--done' },
};

interface QueueTimelineProps {
  rooms: StudioRoom[];
  sessions: BoardSession[];
  bookingSessionCounts: Map<number, number>;
  openTime: string;
  closeTime: string;
  clockOffsetMs: number;
  onSelectFreeSlot: (roomId: number, scheduledStart: string) => void;
  onSelectSession: (session: BoardSession) => void;
}

type RowCell =
  | { kind: 'free'; colIndex: number; time: string }
  | { kind: 'session'; colIndex: number; span: number; session: BoardSession };

export function QueueTimeline({
  rooms,
  sessions,
  bookingSessionCounts,
  openTime,
  closeTime,
  clockOffsetMs,
  onSelectFreeSlot,
  onSelectSession,
}: QueueTimelineProps) {
  const { t } = useTranslation(['queue']);
  const scrollRef = useRef<HTMLDivElement>(null);
  const autoScrolledRef = useRef(false);

  const [nowMinutes, setNowMinutes] = useState<number>(() => nowMinutesFromServer(clockOffsetMs));
  const [nowLabelTime, setNowLabelTime] = useState<string>(() => nowHHmmFromServer(clockOffsetMs));

  useEffect(() => {
    const refreshNow = () => {
      setNowMinutes(nowMinutesFromServer(clockOffsetMs));
      setNowLabelTime(nowHHmmFromServer(clockOffsetMs));
    };
    refreshNow();
    const id = setInterval(refreshNow, 15_000);
    return () => clearInterval(id);
  }, [clockOffsetMs]);

  const slots = useMemo(() => buildFiveMinSlots(openTime, closeTime), [openTime, closeTime]);
  const openMin = useMemo(() => timeMinutes(openTime), [openTime]);
  const closeMin = useMemo(() => timeMinutes(closeTime), [closeTime]);

  const nowInRange = nowMinutes >= openMin && nowMinutes <= closeMin;
  const nowLeftPx = useMemo(() => {
    if (!nowInRange) return null;
    return STICKY_COL_PX + ((nowMinutes - openMin) / 5) * SLOT_WIDTH_PX;
  }, [nowInRange, nowMinutes, openMin]);

  const scrollToNow = useCallback(
    (smooth: boolean) => {
      const el = scrollRef.current;
      if (!el || nowLeftPx === null) return;
      const reducedMotion =
        typeof window !== 'undefined' &&
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      const target = Math.max(0, nowLeftPx - STICKY_COL_PX - Math.max(80, el.clientWidth * 0.25));
      el.scrollTo({ left: target, behavior: smooth && !reducedMotion ? 'smooth' : 'auto' });
    },
    [nowLeftPx],
  );

  // Auto-scroll to GMT+7 "Now" line once on initial board load
  useEffect(() => {
    if (autoScrolledRef.current || nowLeftPx === null || slots.length === 0) return;
    autoScrolledRef.current = true;
    scrollToNow(false);
  }, [nowLeftPx, slots.length, scrollToNow]);

  // Build non-overlapping cell sequences per active Room
  const rowsData = useMemo(() => {
    return rooms.map((room) => {
      const visibleSessions = sessions
        .filter((s) => s.roomId === room.id && s.status !== 'CANCELED' && s.status !== 'NO_SHOW')
        .sort((a, b) => {
          const diff = timeMinutes(a.scheduledStart) - timeMinutes(b.scheduledStart);
          if (diff !== 0) return diff;
          // Prefer active sessions over DONE if both start at same time
          const aActive = a.status !== 'DONE' ? 0 : 1;
          const bActive = b.status !== 'DONE' ? 0 : 1;
          return aActive - bActive;
        });

      const cells: RowCell[] = [];
      let idx = 0;
      while (idx < slots.length) {
        const slotMin = openMin + idx * 5;
        const match = visibleSessions.find((s) => {
          const sStart = timeMinutes(s.scheduledStart);
          return sStart >= slotMin && sStart < slotMin + 5;
        });
        if (match) {
          const span = Math.max(1, Math.min(Math.ceil(match.durationMinutes / 5), slots.length - idx));
          cells.push({ kind: 'session', colIndex: idx, span, session: match });
          idx += span;
        } else {
          cells.push({ kind: 'free', colIndex: idx, time: slots[idx] });
          idx += 1;
        }
      }
      return { room, cells };
    });
  }, [rooms, sessions, slots, openMin]);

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
      focusCell(Math.min(rooms.length - 1, rowIdx + 1), colIdx, 0);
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

  const gridTemplateColumns = `${STICKY_COL_PX}px repeat(${slots.length}, ${SLOT_WIDTH_PX}px)`;
  const totalWidthPx = STICKY_COL_PX + slots.length * SLOT_WIDTH_PX;

  return (
    <section className="card timeline-card" aria-labelledby="timeline-heading">
      <div className="cardhead timeline-card-head">
        <div>
          <h2 id="timeline-heading">{t('queue:timeline.title')}</h2>
          <div className="sub">{t('queue:timeline.subtitle')}</div>
        </div>
        <div className="timeline-toolbar">
          <div className="timeline-legend" aria-label="Status legend">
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
              <span className="timeline-now-pill">{t('queue:timeline.nowLabel', { time: nowLabelTime })}</span>
            </div>
          ) : null}

          <div className="timeline-header-row" style={{ gridTemplateColumns }}>
            <div className="timeline-sticky-col timeline-header-sticky">
              {t('queue:timeline.roomColumn')}
            </div>
            {slots.map((slot) => {
              const mins = timeMinutes(slot);
              const isMajor = mins % 15 === 0;
              return (
                <div
                  key={slot}
                  className={`timeline-time-cell ${isMajor ? 'is-major' : ''}`}
                >
                  {isMajor ? slot : `:${slot.slice(3)}`}
                </div>
              );
            })}
          </div>

          {rowsData.map(({ room, cells }, rowIdx) => (
            <div key={room.id} className="timeline-room-row" style={{ gridTemplateColumns }}>
              <div className="timeline-sticky-col timeline-room-label">
                <strong>{room.name}</strong>
                <small>{t('queue:rooms.duration', { minutes: room.defaultDurationMinutes })}</small>
              </div>

              {cells.map((cell) => {
                if (cell.kind === 'free') {
                  return (
                    <button
                      key={`${room.id}-${cell.time}`}
                      type="button"
                      className="timeline-slot-btn timeline-slot--free"
                      style={{ gridColumn: `${cell.colIndex + 2}` }}
                      data-row-idx={rowIdx}
                      data-col-idx={cell.colIndex}
                      aria-label={t('queue:timeline.freeSlotAria', {
                        room: room.name,
                        time: cell.time,
                      })}
                      onClick={() => onSelectFreeSlot(room.id, cell.time)}
                    >
                      <span aria-hidden="true">+</span>
                    </button>
                  );
                }

                const s = cell.session;
                const meta = STATUS_META[s.status] ?? STATUS_META.WAITING;
                const totalInBooking = bookingSessionCounts.get(s.bookingId) ?? 1;
                const statusText = t(`queue:statuses.${meta.key}`);

                return (
                  <button
                    key={`session-${s.id}`}
                    type="button"
                    className={`timeline-slot-btn timeline-session ${meta.cls}`}
                    style={{ gridColumn: `${cell.colIndex + 2} / span ${cell.span}` }}
                    data-row-idx={rowIdx}
                    data-col-idx={cell.colIndex}
                    onClick={() => onSelectSession(s)}
                  >
                    <span className="timeline-session-top">
                      <span className="timeline-session-icon" aria-hidden="true">
                        {meta.icon}
                      </span>
                      <span className="timeline-session-title">
                        #{s.ticketNumber} {s.guestName}
                      </span>
                      {totalInBooking > 1 ? (
                        <span className="timeline-chain-chip">
                          {s.sequenceOrder}/{totalInBooking}
                        </span>
                      ) : null}
                    </span>
                    <span className="timeline-session-sub">
                      {s.scheduledStart}–{s.scheduledEnd} · {statusText}
                    </span>
                    <span className="sr-only">, {room.name}</span>
                  </button>
                );
              })}
            </div>
          ))}
        </div>
      </div>
      <div className="timeline-foot-hint">{t('queue:timeline.keyboardHint')}</div>
    </section>
  );
}
