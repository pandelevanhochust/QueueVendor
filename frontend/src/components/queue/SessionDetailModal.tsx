'use client';

import { Button } from 'antd';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useBoard } from '@/context/BoardContext';
import { useNotify } from '@/lib/notify';
import { formatVnd } from '@/lib/money';
import { addMinutesHHmm, formatGmt7Time, sessionCountdown } from '@/lib/time';
import type { BoardBooking, BoardSession, SessionStatus, StudioRoom } from '@/lib/types';
import { Frame } from '../Frame';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';

export const SESSION_STATUS_META: Record<SessionStatus, { key: string; icon: string; cls: string }> = {
  WAITING: { key: 'waiting', icon: '◷', cls: 'status-badge--waiting' },
  ON_AIR: { key: 'onAir', icon: '●', cls: 'status-badge--on-air' },
  REMIND: { key: 'remind', icon: '▲', cls: 'status-badge--remind' },
  DONE: { key: 'done', icon: '✓', cls: 'status-badge--done' },
  CANCELED: { key: 'canceled', icon: '✕', cls: 'status-badge--canceled' },
  NO_SHOW: { key: 'noShow', icon: '⊘', cls: 'status-badge--no-show' },
};

type ConfirmKind = 'finish' | 'cancel' | 'no-show' | null;

interface SessionDetailModalProps {
  session: BoardSession;
  booking: BoardBooking | undefined;
  bookingSessions: BoardSession[];
  rooms: StudioRoom[];
  openTime: string;
  closeTime: string;
  clockOffsetMs: number;
  onSelectSession: (sessionId: number) => void;
  onOpenQr?: (target: { bookingId: number; ticketNumber: number; guestName: string }) => void;
  onClose: () => void;
}

export function SessionDetailModal({
  session,
  booking,
  bookingSessions,
  rooms,
  openTime,
  closeTime,
  clockOffsetMs,
  onSelectSession,
  onOpenQr,
  onClose,
}: SessionDetailModalProps) {
  const { t } = useTranslation(['queue', 'common']);
  const auth = useAuth();
  const board = useBoard();
  const notify = useNotify();
  const { language } = useLanguage();

  const ticket = booking?.ticketNumber ?? session.ticketNumber ?? 0;
  const guestName = booking?.guestName || session.guestName;
  const staffNote = booking?.staffNote || '';
  const statusMeta = SESSION_STATUS_META[session.status] ?? SESSION_STATUS_META.WAITING;

  const isBookingActive = useMemo(
    () =>
      bookingSessions.some(
        (s) => s.status === 'WAITING' || s.status === 'ON_AIR' || s.status === 'REMIND',
      ),
    [bookingSessions],
  );

  const isLive = session.status === 'ON_AIR' || session.status === 'REMIND';
  const [tickNow, setTickNow] = useState<number>(() => Date.now());

  useEffect(() => {
    if (!isLive) return;
    setTickNow(Date.now());
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [isLive, session.id]);

  const countdown = useMemo(
    () =>
      isLive
        ? sessionCountdown(session.startedAt, session.durationMinutes, clockOffsetMs, tickNow)
        : null,
    [isLive, session.startedAt, session.durationMinutes, clockOffsetMs, tickNow],
  );

  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [confirmKind, setConfirmKind] = useState<ConfirmKind>(null);

  // Inline Guest Name & Staff Note editor state
  const [editingBooking, setEditingBooking] = useState(false);
  const [editGuestName, setEditGuestName] = useState(guestName);
  const [editStaffNote, setEditStaffNote] = useState(staffNote);

  // Move Session panel state
  const [movingSession, setMovingSession] = useState(false);
  const [moveRoomId, setMoveRoomId] = useState<number>(session.roomId);
  const [moveStart, setMoveStart] = useState<string>(session.scheduledStart);
  const [moveOverride, setMoveOverride] = useState<boolean>(false);

  // Reset sub-panels when switching to another Session in the itinerary
  useEffect(() => {
    setConfirmKind(null);
    setMovingSession(false);
    setActionError(null);
    setMoveRoomId(session.roomId);
    setMoveStart(session.scheduledStart);
    setMoveOverride(false);
  }, [session.id, session.roomId, session.scheduledStart]);

  useEffect(() => {
    setEditGuestName(guestName);
    setEditStaffNote(staffNote);
  }, [booking?.id, guestName, staffNote]);

  // Opening an online Booking is what counts as "staff have seen it".
  const unseenBookingId = booking?.unseen ? booking.id : null;
  const { markOnlineBookingsSeen } = board;
  useEffect(() => {
    if (unseenBookingId !== null) void markOnlineBookingsSeen([unseenBookingId]);
  }, [unseenBookingId, markOnlineBookingsSeen]);

  const roomThemes = rooms.find((r) => r.id === session.roomId)?.themes ?? [];
  const themePreview = roomThemes.find((th) => th.id === session.themeId)?.previewUrl ?? null;

  const handleVerifyPayment = async () => {
    if (!booking) return;
    setActionError(null);
    setBusyAction('verify-payment');
    try {
      const res = await board.verifyPayment(booking.id);
      if (!res.ok) {
        setActionError(res.error ?? t('queue:online.verifyPayment'));
        return;
      }
      notify.success(t('queue:online.verifiedToast', { ticket }));
    } finally {
      setBusyAction(null);
    }
  };

  const isBusy = busyAction !== null;
  const bookingType = booking?.type ?? session.bookingType ?? 'FIXED_TIME';
  const isArrived = Boolean(booking?.arrivedAt ?? session.arrivedAt);
  const isCalled = session.status === 'WAITING' && Boolean(session.calledAt);
  const roomQueueState = board.roomQueueStates.find((q) => q.roomId === session.roomId);
  const isRecommendedCall = roomQueueState?.recommendedSessionId === session.id;

  const handleRecordArrival = async () => {
    const bid = booking?.id ?? session.bookingId;
    setActionError(null);
    setBusyAction('arrival');
    try {
      const res = await board.recordArrival(bid);
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.recordArrival'));
        return;
      }
      notify.success(t('queue:liveQueue.arrivedToast', { ticket }));
    } finally {
      setBusyAction(null);
    }
  };

  const handleCallGuest = async (override: boolean) => {
    setActionError(null);
    setBusyAction(override ? 'override-call' : 'call');
    try {
      const res = await board.callNext(session.roomId, {
        sessionId: session.id,
        override,
      });
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.callGuest'));
        return;
      }
      notify.success(
        t('queue:liveQueue.calledToast', { ticket, room: session.roomName }),
      );
    } finally {
      setBusyAction(null);
    }
  };

  const handleConvertToLive = async () => {
    const bid = booking?.id ?? session.bookingId;
    setActionError(null);
    setBusyAction('convert-to-live');
    try {
      const res = await board.convertToLive(bid);
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.convertToLive'));
        return;
      }
      notify.warning(t('queue:liveQueue.missedCallToast', { ticket }));
    } finally {
      setBusyAction(null);
    }
  };

  const handleMissedCall = async () => {
    setActionError(null);
    setBusyAction('missed-call');
    try {
      const res = await board.missedCall(session.id);
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.missedCall'));
        return;
      }
      notify.warning(t('queue:liveQueue.missedCallToast', { ticket }));
    } finally {
      setBusyAction(null);
    }
  };

  const handleFinishAndCallNext = async () => {
    setActionError(null);
    setConfirmKind(null);
    setBusyAction('finish-next');
    try {
      const res = await board.finishSession(session.id, { callNext: true });
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.finishAndCallNext'));
        return;
      }
      notify.success(
        t('queue:sessionDetail.finishedToast', { ticket, guest: guestName }),
      );
    } finally {
      setBusyAction(null);
    }
  };

  const handleStart = async () => {
    setActionError(null);
    setConfirmKind(null);
    setBusyAction('start');
    try {
      const res = await board.startSession(session.id);
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.start'));
        return;
      }
      notify.success(
        t('queue:sessionDetail.startedToast', {
          ticket,
          guest: guestName,
          room: session.roomName,
        }),
      );
    } finally {
      setBusyAction(null);
    }
  };

  const handleConfirmedAction = async () => {
    if (!confirmKind) return;
    setActionError(null);
    setBusyAction(confirmKind);
    try {
      if (confirmKind === 'finish') {
        const res = await board.finishSession(session.id);
        if (!res.ok) {
          setActionError(res.error ?? t('queue:actions.finish'));
          return;
        }
        setConfirmKind(null);
        notify.success(
          t('queue:sessionDetail.finishedToast', { ticket, guest: guestName }),
        );
      } else if (confirmKind === 'cancel') {
        const res = await board.cancelSession(session.id);
        if (!res.ok) {
          setActionError(res.error ?? t('queue:actions.cancel'));
          return;
        }
        setConfirmKind(null);
        notify.warning(
          t('queue:sessionDetail.canceledToast', { ticket, guest: guestName }),
        );
      } else if (confirmKind === 'no-show') {
        const res = await board.noShowSession(session.id);
        if (!res.ok) {
          setActionError(res.error ?? t('queue:actions.noShow'));
          return;
        }
        setConfirmKind(null);
        notify.warning(
          t('queue:sessionDetail.noShowToast', { ticket, guest: guestName }),
        );
      }
    } finally {
      setBusyAction(null);
    }
  };

  const handleSaveBooking = async (e: FormEvent) => {
    e.preventDefault();
    if (!booking) return;
    setActionError(null);
    setBusyAction('edit-booking');
    try {
      const res = await board.updateBooking(booking.id, {
        guestName: editGuestName,
        staffNote: editStaffNote,
      });
      if (!res.ok) {
        setActionError(res.error ?? t('queue:sessionDetail.saveBooking'));
        return;
      }
      setEditingBooking(false);
      notify.success(t('queue:sessionDetail.bookingUpdatedToast', { ticket }));
    } finally {
      setBusyAction(null);
    }
  };

  const handleMoveSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setActionError(null);
    setBusyAction('move');
    try {
      const res = await board.moveSession(session.id, {
        roomId: moveRoomId,
        scheduledStart: moveStart,
        override: auth.isAdmin ? moveOverride : false,
      });
      if (!res.ok) {
        setActionError(res.error ?? t('queue:actions.move'));
        return;
      }
      const targetRoomName =
        rooms.find((r) => r.id === moveRoomId)?.name ?? session.roomName;
      setMovingSession(false);
      setMoveOverride(false);
      notify.success(
        t('queue:sessionDetail.movedToast', {
          ticket,
          room: targetRoomName,
          time: moveStart,
        }),
      );
    } finally {
      setBusyAction(null);
    }
  };

  const showOverrun = Boolean(session.overrunWarning || booking?.overrunWarning);

  return (
    <Frame
      title={t('queue:sessionDetail.title', { ticket })}
      subtitle={`${guestName} · ${session.roomName} · ${session.scheduledStart}–${session.scheduledEnd} GMT+7`}
      onClose={onClose}
      width={600}
    >
      <div className="session-detail-stack">
        {/* Selected Session Status & Drift-Free Server Countdown Banner */}
        <div
          className={`session-status-banner session-status-banner--${session.status.toLowerCase().replace('_', '-')}`}
          data-testid="session-detail-status-banner"
        >
          <div className="session-status-banner-left">
            <span className={`status-badge ${statusMeta.cls}`}>
              <span aria-hidden="true">{statusMeta.icon}</span>
              {t(`queue:statuses.${statusMeta.key}`)}
            </span>
            <span className="meta-pill">
              {bookingType === 'LIVE'
                ? t('queue:bookingTypes.live')
                : t('queue:bookingTypes.fixedTime')}
            </span>
            <span
              className={`status-badge ${isArrived ? 'status-badge--available' : 'status-badge--waiting'}`}
            >
              {isArrived ? t('queue:liveQueue.arrived') : t('queue:liveQueue.notArrived')}
            </span>
            {isCalled ? (
              <span
                className={`status-badge ${session.callTimedOut ? 'status-badge--remind' : 'status-badge--on-air'}`}
              >
                {session.callTimedOut
                  ? t('queue:liveQueue.callTimedOut')
                  : t('queue:liveQueue.called')}
              </span>
            ) : null}
            {session.arrivalWindowExpired ? (
              <span className="status-badge status-badge--remind">
                {t('queue:liveQueue.arrivalWindowClosed')}
              </span>
            ) : null}
            {session.overrideUsed ? (
              <span className="status-badge status-badge--override">
                <span aria-hidden="true">⚡</span> {t('queue:sessionDetail.overrideBadge')}
              </span>
            ) : null}
            {showOverrun ? (
              <span className="status-badge status-badge--overrun">
                <span aria-hidden="true">⚠</span> {t('queue:timers.overrunBadge')}
              </span>
            ) : null}
          </div>

          <div className="session-status-banner-right">
            {countdown ? (
              <strong
                className={`session-countdown ${countdown.isOverdue || session.status === 'REMIND' ? 'is-overdue' : ''}`}
                data-testid="session-detail-countdown"
              >
                {countdown.isOverdue || session.status === 'REMIND'
                  ? t('queue:sessionDetail.countdownOverdue', { time: countdown.formatted })
                  : t('queue:sessionDetail.countdownRemaining', { time: countdown.formatted })}
              </strong>
            ) : null}
            {session.startedAt ? (
              <span className="session-timestamp-note">
                {t('queue:sessionDetail.startedAtLabel', {
                  time: formatGmt7Time(session.startedAt),
                })}
              </span>
            ) : null}
            {session.finishedAt ? (
              <span className="session-timestamp-note">
                {t('queue:sessionDetail.finishedAtLabel', {
                  time: formatGmt7Time(session.finishedAt),
                })}
              </span>
            ) : null}
          </div>
        </div>

        {showOverrun ? (
          <InlineAlert variant="warning">
            {t('queue:timers.overrunWarning', { ticket })}
          </InlineAlert>
        ) : null}

        {actionError ? <InlineAlert variant="error">{actionError}</InlineAlert> : null}

        {/* Guest Name & Staff Note (Read or Inline Edit for active Bookings) */}
        {editingBooking && booking ? (
          <form className="session-subpanel" onSubmit={handleSaveBooking}>
            <div className="booking-guest-grid">
              <div className="field-group">
                <label htmlFor="edit-booking-guest-name">
                  {t('queue:bookingModal.guestNameLabel')}
                </label>
                <input
                  id="edit-booking-guest-name"
                  type="text"
                  className="native-input"
                  maxLength={120}
                  value={editGuestName}
                  onChange={(e) => setEditGuestName(e.target.value)}
                  disabled={isBusy}
                />
              </div>
              <div className="field-group">
                <label htmlFor="edit-booking-staff-note">
                  {t('queue:bookingModal.staffNoteLabel')}
                </label>
                <input
                  id="edit-booking-staff-note"
                  type="text"
                  className="native-input"
                  maxLength={500}
                  value={editStaffNote}
                  onChange={(e) => setEditStaffNote(e.target.value)}
                  disabled={isBusy}
                />
              </div>
            </div>
            <div className="session-subpanel-actions">
              <Button
                className="touch-btn-sm"
                onClick={() => {
                  setEditingBooking(false);
                  setEditGuestName(guestName);
                  setEditStaffNote(staffNote);
                }}
                disabled={isBusy}
              >
                {t('common:actions.cancel')}
              </Button>
              <Button
                type="primary"
                htmlType="submit"
                className="touch-btn-sm"
                loading={busyAction === 'edit-booking'}
                disabled={isBusy}
              >
                {t('queue:sessionDetail.saveBooking')}
              </Button>
            </div>
          </form>
        ) : (
          <div className="session-booking-summary">
            <div className="detailgrid">
              <div className="detailbox">
                <small>{t('queue:sessionDetail.guestLabel')}</small>
                <b>
                  #{ticket} · {guestName}
                </b>
              </div>
              <div className="detailbox">
                <small>{t('queue:sessionDetail.noteLabel')}</small>
                <b>{staffNote || t('queue:sessionDetail.noNote')}</b>
              </div>
              {booking?.guestPhone ? (
                <div className="detailbox">
                  <small>{t('queue:online.phoneLabel')}</small>
                  <b>
                    <a href={`tel:${booking.guestPhone}`}>{booking.guestPhone}</a>
                  </b>
                </div>
              ) : null}
              {booking?.packageName ? (
                <div className="detailbox">
                  <small>{t('queue:online.packageLabel')}</small>
                  <b>
                    {booking.packageName}
                    {booking.priceVnd != null ? ` · ${formatVnd(booking.priceVnd, language)}` : ''}
                  </b>
                </div>
              ) : null}
              {session.themeName ? (
                <div className="detailbox detailbox--theme">
                  {themePreview ? (
                    // eslint-disable-next-line @next/next/no-img-element -- served by the studio's own bucket
                    <img src={themePreview} alt="" className="theme-thumb" />
                  ) : null}
                  <div>
                    <small>{t('queue:online.themeLabel')}</small>
                    <b>{session.themeName}</b>
                  </div>
                </div>
              ) : null}
            </div>

            {booking?.paymentStatus === 'TO_VERIFY' ? (
              <InlineAlert
                variant="warning"
                title={t('queue:online.toVerifyTitle')}
                action={
                  <Button
                    type="primary"
                    className="touch-btn-sm"
                    loading={busyAction === 'verify-payment'}
                    disabled={isBusy}
                    onClick={() => void handleVerifyPayment()}
                  >
                    {t('queue:online.verifyPayment')}
                  </Button>
                }
              >
                {t('queue:online.toVerifyDesc', {
                  amount: formatVnd(booking.priceVnd ?? 0, language),
                  ref: booking.paymentRef ?? '',
                })}
              </InlineAlert>
            ) : booking?.paymentStatus === 'PAID' ? (
              <span className="status-pill status-pill--active payment-paid-pill">
                <span aria-hidden="true">✓</span>{' '}
                {t('queue:online.paid', { ref: booking.paymentRef ?? '' })}
              </span>
            ) : null}
            <div className="session-edit-trigger-row">
              {onOpenQr ? (
                <Button
                  type="primary"
                  ghost
                  className="touch-btn-sm"
                  data-testid="open-booking-qr-btn"
                  disabled={isBusy}
                  onClick={() =>
                    onOpenQr({
                      bookingId: booking?.id ?? session.bookingId,
                      ticketNumber: ticket,
                      guestName,
                    })
                  }
                >
                  {t('queue:actions.openQr')}
                </Button>
              ) : null}
              {isBookingActive && booking ? (
                <Button
                  className="touch-btn-sm"
                  onClick={() => {
                    setActionError(null);
                    setEditingBooking(true);
                  }}
                  disabled={isBusy}
                >
                  {t('queue:sessionDetail.editBooking')}
                </Button>
              ) : null}
            </div>
          </div>
        )}

        {/* Lifecycle Action Buttons (with loading guards) */}
        {session.status === 'WAITING' ? (
          <div className="session-lifecycle-actions" role="group" aria-label={t('queue:sessionDetail.selectedSession')}>
            {!isArrived ? (
              <Button
                type="primary"
                className="touch-btn"
                loading={busyAction === 'arrival'}
                disabled={isBusy}
                onClick={() => void handleRecordArrival()}
                data-testid="record-arrival-btn"
              >
                {t('queue:actions.recordArrival')}
              </Button>
            ) : !isCalled ? (
              <>
                <Button
                  type="primary"
                  className="touch-btn"
                  loading={busyAction === 'call' || busyAction === 'override-call'}
                  disabled={isBusy}
                  onClick={() => void handleCallGuest(!isRecommendedCall)}
                  data-testid="call-guest-btn"
                >
                  {isRecommendedCall ? t('queue:actions.callGuest') : t('queue:actions.overrideCall')}
                </Button>
                <Button
                  className="touch-btn"
                  loading={busyAction === 'start'}
                  disabled={isBusy}
                  onClick={() => void handleStart()}
                >
                  {t('queue:actions.start')}
                </Button>
              </>
            ) : (
              <>
                <Button
                  type="primary"
                  className="touch-btn"
                  loading={busyAction === 'start'}
                  disabled={isBusy}
                  onClick={() => void handleStart()}
                >
                  {t('queue:actions.start')}
                </Button>
                <Button
                  danger
                  className="touch-btn"
                  loading={busyAction === 'missed-call'}
                  disabled={isBusy}
                  onClick={() => void handleMissedCall()}
                  data-testid="missed-call-btn"
                >
                  {bookingType === 'FIXED_TIME'
                    ? t('queue:actions.convertToLive')
                    : t('queue:actions.missedCall')}
                </Button>
              </>
            )}
            {bookingType === 'FIXED_TIME' && !isCalled ? (
              <Button
                className="touch-btn"
                loading={busyAction === 'convert-to-live'}
                disabled={isBusy}
                onClick={() => void handleConvertToLive()}
                data-testid="convert-to-live-btn"
              >
                {t('queue:actions.convertToLive')}
              </Button>
            ) : null}
            <Button
              className="touch-btn"
              disabled={isBusy}
              onClick={() => {
                setActionError(null);
                setConfirmKind(null);
                setMovingSession((v) => !v);
              }}
            >
              {t('queue:actions.move')}
            </Button>
            <Button
              danger
              className="touch-btn"
              disabled={isBusy}
              onClick={() => {
                setActionError(null);
                setMovingSession(false);
                setConfirmKind('cancel');
              }}
            >
              {t('queue:actions.cancel')}
            </Button>
            <Button
              className="touch-btn"
              disabled={isBusy}
              onClick={() => {
                setActionError(null);
                setMovingSession(false);
                setConfirmKind('no-show');
              }}
            >
              {t('queue:actions.noShow')}
            </Button>
          </div>
        ) : isLive ? (
          <div className="session-lifecycle-actions" role="group" aria-label={t('queue:sessionDetail.selectedSession')}>
            <Button
              type="primary"
              className="touch-btn"
              loading={busyAction === 'finish-next'}
              disabled={isBusy}
              onClick={() => void handleFinishAndCallNext()}
            >
              {t('queue:actions.finishAndCallNext')}
            </Button>
            <Button
              className="touch-btn"
              disabled={isBusy}
              onClick={() => {
                setActionError(null);
                setConfirmKind('finish');
              }}
            >
              {t('queue:actions.finish')}
            </Button>
          </div>
        ) : null}

        {/* Accessible Confirmation Dialog Panel before Finish / Cancel / No-Show */}
        {confirmKind ? (
          <div
            className={`session-confirm-card ${confirmKind === 'finish' ? 'is-finish' : 'is-destructive'}`}
            role="alertdialog"
            aria-labelledby="session-confirm-title"
            aria-describedby="session-confirm-desc"
            data-testid={`confirm-${confirmKind}-dialog`}
          >
            <h3 id="session-confirm-title">
              {confirmKind === 'finish'
                ? t('queue:sessionDetail.confirmFinishTitle')
                : confirmKind === 'cancel'
                  ? t('queue:sessionDetail.confirmCancelTitle')
                  : t('queue:sessionDetail.confirmNoShowTitle')}
            </h3>
            <p id="session-confirm-desc">
              {confirmKind === 'finish'
                ? t('queue:sessionDetail.confirmFinishDesc', {
                    ticket,
                    guest: guestName,
                    room: session.roomName,
                  })
                : confirmKind === 'cancel'
                  ? t('queue:sessionDetail.confirmCancelDesc', {
                      ticket,
                      guest: guestName,
                      time: session.scheduledStart,
                      room: session.roomName,
                    })
                  : t('queue:sessionDetail.confirmNoShowDesc', {
                      ticket,
                      guest: guestName,
                      time: session.scheduledStart,
                      room: session.roomName,
                    })}
            </p>
            <div className="session-subpanel-actions">
              <Button
                className="touch-btn-sm"
                onClick={() => setConfirmKind(null)}
                disabled={isBusy}
              >
                {t('common:actions.back')}
              </Button>
              <Button
                type="primary"
                danger={confirmKind !== 'finish'}
                className="touch-btn-sm"
                loading={busyAction === confirmKind}
                disabled={isBusy}
                onClick={() => void handleConfirmedAction()}
              >
                {confirmKind === 'finish'
                  ? t('queue:sessionDetail.confirmFinishBtn')
                  : confirmKind === 'cancel'
                    ? t('queue:sessionDetail.confirmCancelBtn')
                    : t('queue:sessionDetail.confirmNoShowBtn')}
              </Button>
            </div>
          </div>
        ) : null}

        {/* Move WAITING Session Panel (+ Admin-only bounded override toggle) */}
        {movingSession && session.status === 'WAITING' ? (
          <form
            className="session-subpanel"
            onSubmit={handleMoveSubmit}
            data-testid="move-session-panel"
          >
            <h3 className="session-subpanel-title">
              {t('queue:sessionDetail.moveSectionTitle')}
            </h3>
            <div className="booking-guest-grid">
              <div className="field-group">
                <label htmlFor="move-session-room">
                  {t('queue:sessionDetail.moveRoomLabel')}
                </label>
                <select
                  id="move-session-room"
                  className="native-select"
                  value={moveRoomId}
                  onChange={(e) => setMoveRoomId(Number(e.target.value))}
                  disabled={isBusy}
                >
                  {rooms.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.name}
                    </option>
                  ))}
                </select>
              </div>
              <div className="field-group">
                <label htmlFor="move-session-time">
                  {t('queue:sessionDetail.moveTimeLabel')}
                </label>
                <input
                  id="move-session-time"
                  type="time"
                  required
                  className="native-select"
                  min={openTime}
                  max={addMinutesHHmm(closeTime, -session.durationMinutes)}
                  value={moveStart}
                  onChange={(e) => setMoveStart(e.target.value)}
                  disabled={isBusy}
                />
              </div>
            </div>

            {auth.isAdmin ? (
              <div className="move-override-box">
                <label className="move-override-check" htmlFor="move-session-override">
                  <input
                    id="move-session-override"
                    type="checkbox"
                    checked={moveOverride}
                    onChange={(e) => setMoveOverride(e.target.checked)}
                    disabled={isBusy}
                  />
                  <span>{t('queue:sessionDetail.moveOverrideLabel')}</span>
                </label>
                <p className="move-override-hint">
                  {t('queue:sessionDetail.moveOverrideHint', {
                    open: openTime,
                    close: closeTime,
                  })}
                </p>
              </div>
            ) : null}

            <div className="session-subpanel-actions">
              <Button
                className="touch-btn-sm"
                onClick={() => {
                  setMovingSession(false);
                  setMoveOverride(false);
                }}
                disabled={isBusy}
              >
                {t('common:actions.cancel')}
              </Button>
              <Button
                type="primary"
                htmlType="submit"
                className="touch-btn-sm"
                loading={busyAction === 'move'}
                disabled={isBusy}
              >
                {t('queue:sessionDetail.moveSubmit')}
              </Button>
            </div>
          </form>
        ) : null}

        {/* Full Booking Chained Itinerary */}
        <section aria-labelledby="itinerary-heading">
          <h3 id="itinerary-heading" className="session-itinerary-heading">
            {t('queue:sessionDetail.itineraryTitle', { count: bookingSessions.length })}
          </h3>
          <ol className="session-itinerary-list">
            {bookingSessions.map((item) => {
              const meta = SESSION_STATUS_META[item.status] ?? SESSION_STATUS_META.WAITING;
              const isSelected = item.id === session.id;
              return (
                <li
                  key={item.id}
                  className={`session-itinerary-item ${isSelected ? 'is-selected' : ''}`}
                >
                  <button
                    type="button"
                    className="session-itinerary-btn"
                    onClick={() => onSelectSession(item.id)}
                    aria-current={isSelected ? 'step' : undefined}
                  >
                    <span className="session-itinerary-main">
                      <span className="session-itinerary-seq">
                        {item.sequenceOrder}/{bookingSessions.length}
                      </span>
                      <span className="session-itinerary-copy">
                        <strong>{item.roomName}</strong>
                        <span className="sub">
                          {item.scheduledStart}–{item.scheduledEnd} ({item.durationMinutes}m)
                        </span>
                      </span>
                    </span>
                    <span className="session-itinerary-badges">
                      {item.overrunWarning ? (
                        <span className="status-badge status-badge--overrun">
                          <span aria-hidden="true">⚠</span> {t('queue:timers.overrunBadge')}
                        </span>
                      ) : null}
                      <span className={`status-badge ${meta.cls}`}>
                        <span aria-hidden="true">{meta.icon}</span>
                        {t(`queue:statuses.${meta.key}`)}
                      </span>
                    </span>
                  </button>
                </li>
              );
            })}
          </ol>
        </section>

        <div className="booking-modal-footer">
          <Button className="touch-btn" onClick={onClose} disabled={isBusy}>
            {t('common:actions.close')}
          </Button>
        </div>
      </div>
    </Frame>
  );
}
