'use client';

import { Button } from 'antd';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useBoard } from '@/context/BoardContext';
import { useStudio } from '@/context/StudioContext';
import { playChime } from '@/lib/chime';
import { formatVnd } from '@/lib/money';
import { useNotify } from '@/lib/notify';
import { useLanguage } from './I18nProvider';

const permission = (): NotificationPermission | 'unsupported' =>
  typeof window !== 'undefined' && 'Notification' in window
    ? Notification.permission
    : 'unsupported';

/**
 * Staff Pending Payments inbox & online Booking notification bell.
 * Unverified bank-transfer Checkouts stay completely off the Queue Board until Staff confirm them here.
 */
export function OnlineBookingBell() {
  const { t } = useTranslation(['queue', 'common']);
  const { language } = useLanguage();
  const board = useBoard();
  const studio = useStudio();
  const notify = useNotify();

  const [open, setOpen] = useState(false);
  const [busyToken, setBusyToken] = useState<string | null>(null);
  const [desktop, setDesktop] = useState<NotificationPermission | 'unsupported'>('unsupported');
  const wrapRef = useRef<HTMLDivElement>(null);
  const knownBookingIdsRef = useRef<Set<number> | null>(null);
  const knownPendingRef = useRef<Set<string> | null>(null);

  useEffect(() => setDesktop(permission()), []);

  const pendingPayments = board.pendingCheckouts;

  const unseenItems = useMemo(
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

  const totalCount = pendingPayments.length + unseenItems.length;

  useEffect(() => {
    if (!board.ready || !board.operatingDay) return;
    const known = knownPendingRef.current;
    knownPendingRef.current = new Set([
      ...(known ?? []),
      ...pendingPayments.map((p) => p.token),
    ]);
    if (!known) return;
    const fresh = pendingPayments.filter((p) => !known.has(p.token));
    if (fresh.length === 0) return;

    playChime();
    for (const p of fresh) {
      const text = t('queue:online.pendingPaymentToast', {
        guest: p.guestName,
        amount: formatVnd(p.priceVnd, language),
        ref: p.paymentRef,
      });
      notify.warning(text, 8);
      if (document.hidden && permission() === 'granted') {
        try {
          new Notification(t('queue:online.pendingPaymentsTitle'), {
            body: text,
            tag: `pending-${p.token}`,
          });
        } catch {
          /* ignore */
        }
      }
    }
  }, [pendingPayments, board.ready, board.operatingDay, language, notify, t]);

  useEffect(() => {
    if (!board.ready || !board.operatingDay) return;
    const known = knownBookingIdsRef.current;
    knownBookingIdsRef.current = new Set([
      ...(known ?? []),
      ...unseenItems.map((i) => i.booking.id),
    ]);
    if (!known) return;
    const fresh = unseenItems.filter((i) => !known.has(i.booking.id));
    if (fresh.length === 0) return;

    playChime();
    for (const { booking, session } of fresh) {
      const text = t('queue:online.newToast', {
        ticket: booking.ticketNumber,
        room: session?.roomName ?? '',
        time: session?.scheduledStart ?? '',
      });
      notify.info(text, 8);
    }
  }, [unseenItems, board.ready, board.operatingDay, notify, t]);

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

  const handleConfirmPending = async (token: string, guestName: string) => {
    setBusyToken(`confirm-${token}`);
    try {
      const res = await board.confirmCheckoutPayment(token);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:online.confirmPaymentBtn'));
        return;
      }
      notify.success(t('queue:online.pendingConfirmedToast', { guest: guestName }));
    } finally {
      setBusyToken(null);
    }
  };

  const handleRejectPending = async (token: string, guestName: string) => {
    setBusyToken(`reject-${token}`);
    try {
      const res = await board.rejectCheckoutPayment(token);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:online.rejectPaymentBtn'));
        return;
      }
      notify.warning(t('queue:online.pendingRejectedToast', { guest: guestName }));
    } finally {
      setBusyToken(null);
    }
  };

  return (
    <div className="booking-bell-wrap" ref={wrapRef}>
      <button
        type="button"
        className={`booking-bell ${totalCount > 0 ? 'has-items' : ''}`}
        aria-expanded={open}
        aria-label={t('queue:online.bellAria', { count: totalCount })}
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
        {totalCount > 0 ? <span className="booking-bell-count">{totalCount}</span> : null}
      </button>

      {open ? (
        <div className="booking-bell-popover" data-testid="pending-payments-popover">
          <strong>
            {t('queue:online.pendingPaymentsTitle')} ({pendingPayments.length})
          </strong>
          {pendingPayments.length === 0 ? (
            <p className="field-hint">{t('queue:online.pendingPaymentsEmpty')}</p>
          ) : (
            <ul className="booking-bell-list">
              {pendingPayments.map((p) => (
                <li key={p.token} className="pending-payment-item" data-testid={`pending-checkout-${p.token}`}>
                  <div className="pending-payment-card">
                    <strong>
                      {p.guestName} · {p.guestPhone}
                    </strong>
                    <span>
                      {p.roomName} ·{' '}
                      {p.bookingType === 'LIVE'
                        ? t('queue:bookingTypes.live')
                        : `${p.scheduledStart}–${p.scheduledEnd}`}
                    </span>
                    <span>
                      {p.packageName} · <b>{formatVnd(p.priceVnd, language)}</b> ·{' '}
                      <code>{p.paymentRef}</code>
                    </span>
                    <div className="pending-payment-actions">
                      <Button
                        size="small"
                        type="primary"
                        loading={busyToken === `confirm-${p.token}`}
                        disabled={busyToken !== null}
                        onClick={() => void handleConfirmPending(p.token, p.guestName)}
                        data-testid={`confirm-payment-${p.token}`}
                      >
                        {t('queue:online.confirmPaymentBtn')}
                      </Button>
                      <Button
                        size="small"
                        danger
                        loading={busyToken === `reject-${p.token}`}
                        disabled={busyToken !== null}
                        onClick={() => void handleRejectPending(p.token, p.guestName)}
                        data-testid={`reject-payment-${p.token}`}
                      >
                        {t('queue:online.rejectPaymentBtn')}
                      </Button>
                    </div>
                  </div>
                </li>
              ))}
            </ul>
          )}

          {unseenItems.length > 0 ? (
            <>
              <strong style={{ marginTop: 8, display: 'block' }}>{t('queue:online.bellTitle')}</strong>
              <ul className="booking-bell-list">
                {unseenItems.map(({ booking, session }) => (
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
                    </button>
                  </li>
                ))}
              </ul>
              <Button
                className="touch-btn-sm"
                onClick={() =>
                  void board.markOnlineBookingsSeen(unseenItems.map((i) => i.booking.id))
                }
              >
                {t('queue:online.markAllSeen')}
              </Button>
            </>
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
