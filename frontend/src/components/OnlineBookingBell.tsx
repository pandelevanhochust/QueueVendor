'use client';

import { Button } from 'antd';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useBoard } from '@/context/BoardContext';
import { useStudio } from '@/context/StudioContext';
import { playChime } from '@/lib/chime';
import { useNotify } from '@/lib/notify';

const permission = (): NotificationPermission | 'unsupported' =>
  typeof window !== 'undefined' && 'Notification' in window
    ? Notification.permission
    : 'unsupported';

/**
 * Tells staff about online Bookings nobody has opened yet: badge, toast, chime and, if allowed, a desktop
 * notification. It reads the board the app already polls, so it works on every page.
 */
export function OnlineBookingBell() {
  const { t } = useTranslation(['queue', 'common']);
  const board = useBoard();
  const studio = useStudio();
  const notify = useNotify();

  const [open, setOpen] = useState(false);
  const [desktop, setDesktop] = useState<NotificationPermission | 'unsupported'>('unsupported');
  const wrapRef = useRef<HTMLDivElement>(null);
  const knownIdsRef = useRef<Set<number> | null>(null);

  useEffect(() => setDesktop(permission()), []);

  const items = useMemo(
    () =>
      board.bookings
        .filter((b) => b.unseen)
        .map((booking) => ({
          booking,
          session: board.sessions.find((s) => s.bookingId === booking.id),
        }))
        .sort((a, b) => b.booking.id - a.booking.id),
    [board.bookings, board.sessions],
  );

  useEffect(() => {
    if (!board.ready || !board.operatingDay) return;
    const known = knownIdsRef.current;
    knownIdsRef.current = new Set([...(known ?? []), ...items.map((i) => i.booking.id)]);
    // Bookings already waiting when the page opens only show in the badge.
    if (!known) return;
    const fresh = items.filter((i) => !known.has(i.booking.id));
    if (fresh.length === 0) return;

    playChime();
    for (const { booking, session } of fresh) {
      const text = t('queue:online.newToast', {
        ticket: booking.ticketNumber,
        room: session?.roomName ?? '',
        time: session?.scheduledStart ?? '',
      });
      notify.info(text, 8);
      if (document.hidden && permission() === 'granted') {
        try {
          new Notification(t('queue:online.bellTitle'), { body: text, tag: `booking-${booking.id}` });
        } catch {
          /* some mobile browsers only allow notifications from a service worker */
        }
      }
    }
  }, [items, board.ready, board.operatingDay, notify, t]);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (e: MouseEvent) => {
      if (!wrapRef.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  return (
    <div className="booking-bell-wrap" ref={wrapRef}>
      <button
        type="button"
        className={`booking-bell ${items.length > 0 ? 'has-items' : ''}`}
        aria-expanded={open}
        aria-label={t('queue:online.bellAria', { count: items.length })}
        data-testid="online-booking-bell"
        onClick={() => setOpen((v) => !v)}
      >
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path
            d="M6 10a6 6 0 1 1 12 0c0 5 2 6 2 7H4c0-1 2-2 2-7Zm4 10a2 2 0 0 0 4 0"
            stroke="currentColor"
            strokeWidth="1.8"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </svg>
        {items.length > 0 ? <span className="booking-bell-count">{items.length}</span> : null}
      </button>

      {open ? (
        <div className="booking-bell-popover">
          <strong>{t('queue:online.bellTitle')}</strong>
          {items.length === 0 ? (
            <p className="field-hint">{t('queue:online.bellEmpty')}</p>
          ) : (
            <ul className="booking-bell-list">
              {items.map(({ booking, session }) => (
                <li key={booking.id}>
                  <button
                    type="button"
                    onClick={() => {
                      setOpen(false);
                      board.focusBooking(booking.id);
                      studio.setActiveSection('queue');
                    }}
                  >
                    <strong>
                      #{booking.ticketNumber} {booking.guestName}
                    </strong>
                    <span>
                      {session ? `${session.scheduledStart} · ${session.roomName}` : ''}
                      {booking.packageName ? ` · ${booking.packageName}` : ''}
                    </span>
                    {booking.paymentStatus === 'TO_VERIFY' ? (
                      <span className="timeline-unpaid-chip">{t('queue:online.toVerifyChip')}</span>
                    ) : null}
                  </button>
                </li>
              ))}
            </ul>
          )}
          {items.length > 0 ? (
            <Button
              className="touch-btn-sm"
              onClick={() => void board.markOnlineBookingsSeen(items.map((i) => i.booking.id))}
            >
              {t('queue:online.markAllSeen')}
            </Button>
          ) : null}
          {desktop === 'default' ? (
            <Button
              className="touch-btn-sm"
              onClick={() => void Notification.requestPermission().then(setDesktop)}
            >
              {t('queue:online.enableDesktop')}
            </Button>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
