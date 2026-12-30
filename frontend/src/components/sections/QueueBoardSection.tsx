'use client';

import { Button } from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useBoard } from '@/context/BoardContext';
import { useStudio } from '@/context/StudioContext';
import { useNotify } from '@/lib/notify';
import { firstFreeStart, minutesForShoots } from '@/lib/duration';
import {
  minutesToHHmm,
  nowMinutesFromServer,
  sessionCountdown,
  timeMinutes,
} from '@/lib/time';
import type { BoardSession, NextGuestReminder, StudioRoom } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';
import { ThemeStrip } from '../ThemeStrip';
import { BookingQrModal } from '../queue/BookingQrModal';
import { CreateBookingModal } from '../queue/CreateBookingModal';
import { QueueTimeline } from '../queue/QueueTimeline';
import { SessionDetailModal } from '../queue/SessionDetailModal';
import { StudioQuickSetup } from '../setup/StudioQuickSetup';

const LAYOUT_STORAGE_KEY = 'favori_queue_board_layout';
type BoardLayout = 'horizontal' | 'vertical';

export function QueueBoardSection() {
  const { t } = useTranslation(['queue', 'admin', 'common']);
  const auth = useAuth();
  const studio = useStudio();
  const board = useBoard();
  const notify = useNotify();
  const [setupInProgress, setSetupInProgress] = useState(false);
  const [invitingSessionId, setInvitingSessionId] = useState<number | null>(null);
  const [roomActionBusy, setRoomActionBusy] = useState<string | null>(null);
  const [undoBusy, setUndoBusy] = useState(false);
  const [boardLayout, setBoardLayout] = useState<BoardLayout>('vertical');

  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(LAYOUT_STORAGE_KEY);
      if (saved === 'vertical' || saved === 'horizontal') {
        setBoardLayout(saved);
      }
    } catch {
      /* ignore storage access errors */
    }
  }, []);

  const handleChangeLayout = (next: BoardLayout) => {
    setBoardLayout(next);
    try {
      window.localStorage.setItem(LAYOUT_STORAGE_KEY, next);
    } catch {
      /* ignore storage access errors */
    }
  };

  const [bookingDraft, setBookingDraft] = useState<{
    roomId: number;
    scheduledStart: string;
  } | null>(null);
  const [selectedSessionId, setSelectedSessionId] = useState<number | null>(null);
  const [qrTarget, setQrTarget] = useState<{
    bookingId: number;
    ticketNumber: number;
    guestName: string;
  } | null>(null);

  const shouldAutoStartSetup =
    auth.isAdmin && !studio.quickSetupSkipped && studio.rooms.length === 0;

  useEffect(() => {
    if (shouldAutoStartSetup) {
      setSetupInProgress(true);
    }
  }, [shouldAutoStartSetup]);

  const showQuickSetup = auth.isAdmin && (shouldAutoStartSetup || setupInProgress);

  // Prefer live board rooms/operatingDay once loaded, falling back to StudioContext immediately after Quick Setup
  const activeRooms: StudioRoom[] =
    board.ready && board.rooms.length > 0 ? board.rooms : studio.activeRooms;
  const operatingDay = board.operatingDay ?? studio.operatingDay;
  const openTime = operatingDay?.openTime ?? auth.studio?.defaultOpenTime ?? '09:00';
  const closeTime = operatingDay?.closeTime ?? auth.studio?.defaultCloseTime ?? '21:00';
  const nextTicket = operatingDay?.nextTicketNumber ?? 1;

  const hasLiveSession = useMemo(
    () => board.sessions.some((s) => s.status === 'ON_AIR' || s.status === 'REMIND'),
    [board.sessions],
  );
  const [tickNow, setTickNow] = useState<number>(() => Date.now());

  useEffect(() => {
    if (!hasLiveSession) return;
    setTickNow(Date.now());
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [hasLiveSession]);

  const bookingMap = useMemo(() => {
    return new Map(board.bookings.map((b) => [b.id, b]));
  }, [board.bookings]);

  const bookingSessionCounts = useMemo(() => {
    const counts = new Map<number, number>();
    for (const s of board.sessions) {
      if (s.status === 'CANCELED' || s.status === 'NO_SHOW') continue;
      counts.set(s.bookingId, (counts.get(s.bookingId) ?? 0) + 1);
    }
    return counts;
  }, [board.sessions]);

  const roomQueueMap = useMemo(
    () => new Map(board.roomQueueStates.map((q) => [q.roomId, q])),
    [board.roomQueueStates],
  );

  const sessionMap = useMemo(
    () => new Map(board.sessions.map((s) => [s.id, s])),
    [board.sessions],
  );

  const handleCallNextRoom = async (roomId: number, roomName: string) => {
    setRoomActionBusy(`call-${roomId}`);
    try {
      const res = await board.callNext(roomId);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.callNext'));
        return;
      }
      const ticket = res.session?.ticketNumber ?? 0;
      notify.success(t('queue:liveQueue.calledToast', { ticket, room: roomName }));
    } finally {
      setRoomActionBusy(null);
    }
  };

  const handleStartCalledSession = async (s: BoardSession) => {
    setRoomActionBusy(`start-${s.id}`);
    try {
      const res = await board.startSession(s.id);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.start'));
        return;
      }
      notify.success(
        t('queue:sessionDetail.startedToast', {
          ticket: s.ticketNumber ?? 0,
          guest: s.guestName,
          room: s.roomName,
        }),
      );
    } finally {
      setRoomActionBusy(null);
    }
  };

  const handleMissedCallQuick = async (s: BoardSession) => {
    setRoomActionBusy(`missed-${s.id}`);
    try {
      const res = await board.missedCall(s.id);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.missedCall'));
        return;
      }
      notify.warning(t('queue:liveQueue.missedCallToast', { ticket: s.ticketNumber ?? 0 }));
    } finally {
      setRoomActionBusy(null);
    }
  };

  const handleFinishAndCallNext = async (s: BoardSession) => {
    setRoomActionBusy(`finish-next-${s.id}`);
    try {
      const res = await board.finishSession(s.id, { callNext: true });
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.finishAndCallNext'));
        return;
      }
      notify.success(
        t('queue:sessionDetail.finishedToast', {
          ticket: s.ticketNumber ?? 0,
          guest: s.guestName,
        }),
      );
    } finally {
      setRoomActionBusy(null);
    }
  };

  const handleUndoLatest = async () => {
    if (!board.latestUndoableEvent || undoBusy) return;
    setUndoBusy(true);
    try {
      const res = await board.undoEvent(board.latestUndoableEvent.id);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.undo'));
        return;
      }
      notify.success(t('queue:liveQueue.undoneToast'));
    } finally {
      setUndoBusy(false);
    }
  };

  const roomStats = useMemo(() => {
    const map = new Map<
      number,
      { onAir: number; remind: number; waiting: number; liveSession: BoardSession | null }
    >();
    for (const r of activeRooms) {
      map.set(r.id, { onAir: 0, remind: 0, waiting: 0, liveSession: null });
    }
    for (const s of board.sessions) {
      const stat = map.get(s.roomId);
      if (!stat) continue;
      if (s.status === 'ON_AIR') {
        stat.onAir++;
        if (!stat.liveSession) stat.liveSession = s;
      } else if (s.status === 'REMIND') {
        stat.remind++;
        stat.liveSession = s;
      } else if (s.status === 'WAITING') {
        stat.waiting++;
      }
    }
    return map;
  }, [activeRooms, board.sessions]);

  /** First minute the Room is free from now on; the block before it does not have to end on a 5-minute mark. */
  const pickDefaultSlotForRoom = (roomId: number): string => {
    const room = activeRooms.find((r) => r.id === roomId);
    const duration = room ? minutesForShoots(room, 1) : 10;
    const openMin = timeMinutes(openTime);
    const closeMin = timeMinutes(closeTime);
    const nowMin = Math.max(openMin, Math.ceil(nowMinutesFromServer(board.clockOffsetMs)));
    const blocks = [
      ...board.sessions.filter(
        (s) => s.status === 'WAITING' || s.status === 'ON_AIR' || s.status === 'REMIND',
      ),
      ...board.holds,
    ]
      .filter((b) => b.roomId === roomId)
      .map((b) => {
        const start = timeMinutes(b.scheduledStart);
        return { start, end: start + b.durationMinutes };
      });
    return minutesToHHmm(
      firstFreeStart(blocks, duration, nowMin, closeMin) ??
        firstFreeStart(blocks, duration, openMin, closeMin) ??
        openMin,
    );
  };

  const openBookingModal = (roomId?: number, scheduledStart?: string) => {
    if (activeRooms.length === 0) return;
    const targetRoomId = roomId ?? activeRooms[0].id;
    const targetStart = scheduledStart ?? pickDefaultSlotForRoom(targetRoomId);
    setBookingDraft({ roomId: targetRoomId, scheduledStart: targetStart });
  };

  const openRoomsAdmin = () => {
    studio.setAdminTab('rooms-hours');
    studio.setActiveSection('admin');
  };

  const handleQuickInviteFromReminder = async (rem: NextGuestReminder) => {
    setInvitingSessionId(rem.nextSessionId);
    try {
      const res = await board.startSession(rem.nextSessionId);
      if (!res.ok) {
        notify.error(res.error ?? t('queue:actions.start'));
        return;
      }
      notify.success(
        t('queue:sessionDetail.startedToast', {
          ticket: rem.nextTicketNumber ?? 0,
          guest: rem.nextGuestName,
          room: rem.roomName,
        }),
      );
    } finally {
      setInvitingSessionId(null);
    }
  };

  const handleDragMove = async (session: BoardSession, roomId: number, scheduledStart: string) => {
    const res = await board.moveSession(session.id, { roomId, scheduledStart });
    if (!res.ok) {
      notify.error(res.error ?? t('queue:actions.move'));
      return;
    }
    notify.success(
      t('queue:sessionDetail.movedToast', {
        ticket: session.ticketNumber ?? 0,
        room: activeRooms.find((r) => r.id === roomId)?.name ?? session.roomName,
        time: scheduledStart,
      }),
    );
  };

  const { focusedBookingId, focusBooking } = board;
  useEffect(() => {
    if (focusedBookingId === null) return;
    const target = board.sessions.find((s) => s.bookingId === focusedBookingId);
    if (target) setSelectedSessionId(target.id);
    focusBooking(null);
  }, [focusedBookingId, focusBooking, board.sessions]);

  const selectedSession: BoardSession | undefined = useMemo(
    () => (selectedSessionId ? board.sessions.find((s) => s.id === selectedSessionId) : undefined),
    [selectedSessionId, board.sessions],
  );

  const selectedBookingSessions = useMemo(() => {
    if (!selectedSession) return [];
    return board.sessions
      .filter((s) => s.bookingId === selectedSession.bookingId)
      .sort((a, b) => a.sequenceOrder - b.sequenceOrder || a.id - b.id);
  }, [selectedSession, board.sessions]);

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('queue:title')}</h1>
          <p>{t('queue:subtitle')}</p>
        </div>
        <div className="queue-heading-right">
          <div className="day-summary-pills">
            <span className="meta-pill">
              {t('queue:operatingDay.hoursLabel', { open: openTime, close: closeTime })}
            </span>
            <span className="meta-pill">
              {t('queue:operatingDay.nextTicket', { number: nextTicket })}
            </span>
          </div>
          {!showQuickSetup && activeRooms.length > 0 ? (
            <>
              <div
                className="layout-switcher"
                role="group"
                aria-label={t('queue:layout.groupAria')}
                data-testid="board-layout-toggle"
              >
                <button
                  type="button"
                  className={`layout-switcher__btn ${boardLayout === 'horizontal' ? 'is-active' : ''}`}
                  aria-pressed={boardLayout === 'horizontal'}
                  aria-label={t('queue:layout.horizontal')}
                  title={t('queue:layout.horizontal')}
                  data-testid="board-layout-horizontal"
                  onClick={() => handleChangeLayout('horizontal')}
                >
                  <svg width="18" height="18" viewBox="0 0 18 18" fill="none" aria-hidden="true">
                    <rect x="2" y="2.5" width="14" height="5" rx="1.5" stroke="currentColor" strokeWidth="1.6" />
                    <rect x="2" y="10.5" width="14" height="5" rx="1.5" stroke="currentColor" strokeWidth="1.6" />
                  </svg>
                </button>
                <button
                  type="button"
                  className={`layout-switcher__btn ${boardLayout === 'vertical' ? 'is-active' : ''}`}
                  aria-pressed={boardLayout === 'vertical'}
                  aria-label={t('queue:layout.vertical')}
                  title={t('queue:layout.vertical')}
                  data-testid="board-layout-vertical"
                  onClick={() => handleChangeLayout('vertical')}
                >
                  <svg width="18" height="18" viewBox="0 0 18 18" fill="none" aria-hidden="true">
                    <rect x="2" y="2.5" width="8.5" height="13" rx="1.5" stroke="currentColor" strokeWidth="1.6" />
                    <rect x="12.5" y="2.5" width="3.5" height="13" rx="1.5" stroke="currentColor" strokeWidth="1.6" />
                  </svg>
                </button>
              </div>
              <Button
                type="primary"
                className="touch-btn"
                onClick={() => openBookingModal()}
              >
                + {t('queue:actions.newBooking')}
              </Button>
            </>
          ) : null}
        </div>
      </div>

      {/* Shared Non-Blocking 2-Minute Next-Guest Reminder Banner */}
      {!showQuickSetup && board.nextGuestReminders.length > 0 ? (
        <div data-testid="next-guest-reminders-banner">
          <InlineAlert variant="warning" title={t('queue:timers.nextGuestTitle')}>
            <ul className="next-guest-reminder-list">
              {board.nextGuestReminders.map((rem) => (
                <li key={rem.roomId} className="next-guest-reminder-row">
                  <span>
                    {t('queue:timers.nextGuestItem', {
                      room: rem.roomName,
                      minutes: rem.idleMinutes,
                      ticket: rem.nextTicketNumber ?? 0,
                      guest: rem.nextGuestName,
                      time: rem.nextScheduledStart,
                    })}
                  </span>
                  <div className="next-guest-reminder-actions">
                    <Button
                      type="primary"
                      className="touch-btn-sm"
                      loading={invitingSessionId === rem.nextSessionId}
                      disabled={invitingSessionId !== null}
                      onClick={() => void handleQuickInviteFromReminder(rem)}
                    >
                      {t('queue:timers.inviteNextBtn', { ticket: rem.nextTicketNumber ?? 0 })}
                    </Button>
                    <Button
                      className="touch-btn-sm"
                      disabled={invitingSessionId !== null}
                      onClick={() => setSelectedSessionId(rem.nextSessionId)}
                    >
                      {t('queue:timers.inspectNextBtn')}
                    </Button>
                  </div>
                </li>
              ))}
            </ul>
          </InlineAlert>
        </div>
      ) : null}

      {showQuickSetup ? (
        <StudioQuickSetup
          onComplete={() => {
            setSetupInProgress(false);
            void board.syncNow();
          }}
          onSkip={() => {
            setSetupInProgress(false);
            studio.skipQuickSetup();
          }}
        />
      ) : studio.rooms.length === 0 && activeRooms.length === 0 ? (
        <section className="card empty-state-card" aria-labelledby="empty-rooms-heading">
          <h2 id="empty-rooms-heading">{t('queue:empty.noRoomsTitle')}</h2>
          <p>
            {auth.isAdmin ? t('queue:empty.noRoomsAdminDesc') : t('queue:empty.noRoomsStaffDesc')}
          </p>
          {auth.isAdmin ? (
            <div className="empty-state-actions">
              <Button
                type="primary"
                className="touch-btn"
                onClick={() => {
                  studio.resumeQuickSetup();
                  setSetupInProgress(true);
                }}
              >
                {t('queue:empty.resumeQuickSetup')}
              </Button>
              <Button className="touch-btn" onClick={openRoomsAdmin}>
                {t('queue:empty.openRoomsHours')}
              </Button>
            </div>
          ) : null}
        </section>
      ) : activeRooms.length === 0 ? (
        <section className="card empty-state-card" aria-labelledby="all-archived-heading">
          <h2 id="all-archived-heading">{t('queue:empty.allArchivedTitle')}</h2>
          <p>{t('queue:empty.allArchivedDesc')}</p>
          {auth.isAdmin ? (
            <div className="empty-state-actions">
              <Button type="primary" className="touch-btn" onClick={openRoomsAdmin}>
                {t('queue:empty.openRoomsHours')}
              </Button>
            </div>
          ) : null}
        </section>
      ) : (
        <div
          className={`queue-board-content queue-board-content--${boardLayout}`}
          data-testid="queue-board-content"
          data-layout={boardLayout}
        >
          <div className="queue-timeline-pane">
            <QueueTimeline
              rooms={activeRooms}
              sessions={board.sessions}
              holds={board.holds}
              bookings={bookingMap}
              bookingSessionCounts={bookingSessionCounts}
              openTime={openTime}
              closeTime={closeTime}
              clockOffsetMs={board.clockOffsetMs}
              onSelectFreeSlot={(roomId, scheduledStart) =>
                openBookingModal(roomId, scheduledStart)
              }
              onSelectSession={(session) => setSelectedSessionId(session.id)}
              onMoveSession={(session, roomId, start) =>
                void handleDragMove(session, roomId, start)
              }
            />
          </div>

          <section className="card queue-rooms-pane" aria-labelledby="active-rooms-heading">
            <div className="cardhead">
              <div>
                <h2 id="active-rooms-heading">
                  {t('queue:rooms.sectionTitle', { count: activeRooms.length })}
                </h2>
                <div className="sub">
                  {board.sessions.length === 0
                    ? t('queue:operatingDay.cleanStart')
                    : t('queue:operatingDay.readyForBookings')}
                </div>
              </div>
              {auth.isAdmin ? (
                <Button className="touch-btn" onClick={openRoomsAdmin}>
                  {t('queue:rooms.manageRooms')}
                </Button>
              ) : null}
            </div>

            <div className="flat-room-grid">
              {activeRooms.map((room) => {
                const stats = roomStats.get(room.id) ?? {
                  onAir: 0,
                  remind: 0,
                  waiting: 0,
                  liveSession: null,
                };
                const activeCount = stats.onAir + stats.remind;
                const statusBadge =
                  stats.remind > 0
                    ? {
                        label: t('queue:statuses.remind'),
                        icon: '▲',
                        cls: 'status-badge--remind',
                      }
                    : stats.onAir > 0
                      ? {
                          label: t('queue:statuses.onAir'),
                          icon: '●',
                          cls: 'status-badge--on-air',
                        }
                      : {
                          label: t('queue:rooms.available'),
                          icon: '✓',
                          cls: 'status-badge--available',
                        };

                const liveSession = stats.liveSession;
                const liveCountdown = liveSession
                  ? sessionCountdown(
                      liveSession.startedAt,
                      liveSession.durationMinutes,
                      board.clockOffsetMs,
                      tickNow,
                    )
                  : null;
                const rq = roomQueueMap.get(room.id);
                const calledSession =
                  rq?.calledSessionId != null ? sessionMap.get(rq.calledSessionId) : undefined;

                return (
                  <article
                    key={room.id}
                    className={`flat-room-card room-card-interactive ${stats.remind > 0 || rq?.callTimedOut ? 'flat-room-card--remind' : ''}`}
                    data-testid={`room-card-${room.id}`}
                  >
                    <div className="flat-room-card-top">
                      <h3 className="room-card-heading">
                        <button
                          type="button"
                          className="room-card-btn"
                          aria-label={t('queue:rooms.cardAria', {
                            name: room.name,
                            status: statusBadge.label,
                            active: activeCount,
                            waiting: stats.waiting,
                          })}
                          onClick={() => openBookingModal(room.id)}
                        >
                          {room.name}
                        </button>
                      </h3>
                      <span className={`status-badge ${statusBadge.cls}`}>
                        <span aria-hidden="true">{statusBadge.icon}</span> {statusBadge.label}
                      </span>
                    </div>

                    {liveSession ? (
                      <div className="room-card-live-row">
                        <button
                          type="button"
                          className={`room-card-live-strip ${liveSession.status === 'REMIND' ? 'is-remind' : ''}`}
                          onClick={() => setSelectedSessionId(liveSession.id)}
                        >
                          <span className="room-card-live-guest">
                            #{liveSession.ticketNumber} {liveSession.guestName}
                          </span>
                          {liveCountdown ? (
                            <strong className="room-card-live-timer">
                              {liveCountdown.isOverdue || liveSession.status === 'REMIND'
                                ? t('queue:timers.overdueShort', { time: liveCountdown.formatted })
                                : t('queue:timers.remainingShort', { time: liveCountdown.formatted })}
                            </strong>
                          ) : null}
                        </button>
                        <Button
                          size="small"
                          type="primary"
                          className="room-quick-action-btn"
                          loading={roomActionBusy === `finish-next-${liveSession.id}`}
                          disabled={roomActionBusy !== null}
                          onClick={() => void handleFinishAndCallNext(liveSession)}
                        >
                          {t('queue:actions.finishAndCallNext')}
                        </Button>
                      </div>
                    ) : calledSession ? (
                      <div
                        className={`room-card-called-box ${rq?.callTimedOut || calledSession.callTimedOut ? 'is-timeout' : ''}`}
                        data-testid={`room-called-${room.id}`}
                      >
                        <div className="room-card-called-top">
                          <button
                            type="button"
                            className="room-card-called-link"
                            onClick={() => setSelectedSessionId(calledSession.id)}
                          >
                            <strong>
                              {t('queue:liveQueue.called')}: #{calledSession.ticketNumber}{' '}
                              {calledSession.guestName}
                            </strong>
                          </button>
                          {rq?.callTimedOut || calledSession.callTimedOut ? (
                            <span className="status-badge status-badge--remind">
                              {t('queue:liveQueue.callTimedOut')}
                            </span>
                          ) : null}
                        </div>
                        <div className="room-card-called-actions">
                          <Button
                            size="small"
                            type="primary"
                            loading={roomActionBusy === `start-${calledSession.id}`}
                            disabled={roomActionBusy !== null}
                            onClick={() => void handleStartCalledSession(calledSession)}
                          >
                            {t('queue:actions.start')}
                          </Button>
                          <Button
                            size="small"
                            danger
                            loading={roomActionBusy === `missed-${calledSession.id}`}
                            disabled={roomActionBusy !== null}
                            onClick={() => void handleMissedCallQuick(calledSession)}
                          >
                            {t('queue:actions.missedCall')}
                          </Button>
                        </div>
                      </div>
                    ) : rq ? (
                      <div className="room-card-r4-bar">
                        {rq.decisionKind === 'CALL' && rq.recommendedTicketNumber != null ? (
                          <Button
                            size="small"
                            type="primary"
                            loading={roomActionBusy === `call-${room.id}`}
                            disabled={roomActionBusy !== null}
                            onClick={() => void handleCallNextRoom(room.id, room.name)}
                            data-testid={`room-call-next-${room.id}`}
                          >
                            {t('queue:liveQueue.callRecommended', {
                              ticket: rq.recommendedTicketNumber,
                            })}
                          </Button>
                        ) : rq.decisionKind === 'HOLD_FOR_FIXED' &&
                          rq.recommendedTicketNumber != null ? (
                          <span className="meta-pill meta-pill--hold">
                            {t('queue:liveQueue.holdingForFixed', {
                              ticket: rq.recommendedTicketNumber,
                            })}
                          </span>
                        ) : rq.decisionKind === 'FIXED_WINDOW_CLOSED' &&
                          rq.recommendedTicketNumber != null ? (
                          <button
                            type="button"
                            className="meta-pill meta-pill--warn"
                            onClick={() =>
                              rq.recommendedSessionId != null &&
                              setSelectedSessionId(rq.recommendedSessionId)
                            }
                          >
                            {t('queue:liveQueue.windowClosedFor', {
                              ticket: rq.recommendedTicketNumber,
                            })}
                          </button>
                        ) : null}
                      </div>
                    ) : null}

                    {room.description ? (
                      <p className="flat-room-card-desc">{room.description}</p>
                    ) : null}

                    <div className="room-card-counts">
                      {t('queue:rooms.counts', {
                        active: activeCount,
                        waiting: stats.waiting,
                      })}
                    </div>

                    <div className="flat-room-card-meta">
                      <span className="meta-pill">
                        {t('queue:rooms.duration', { minutes: room.defaultDurationMinutes })}
                      </span>
                      {rq ? (
                        <span className="meta-pill">
                          {rq.acceptsLiveBooking
                            ? t('queue:liveQueue.waitRange', {
                                min: rq.waitRangeMin,
                                max: rq.waitRangeMax,
                              })
                            : t('queue:liveQueue.liveClosed')}
                        </span>
                      ) : null}
                      {!room.themes?.length && room.backdropTheme ? (
                        <span className="meta-pill">{room.backdropTheme}</span>
                      ) : null}
                    </div>
                    <ThemeStrip themes={room.themes} />
                  </article>
                );
              })}
            </div>
          </section>
        </div>
      )}

      {bookingDraft ? (
        <CreateBookingModal
          rooms={activeRooms}
          openTime={openTime}
          closeTime={closeTime}
          nextTicketNumber={nextTicket}
          initialRoomId={bookingDraft.roomId}
          initialStartTime={bookingDraft.scheduledStart}
          onCreatedAndOpenQr={(createdBooking) => {
            setBookingDraft(null);
            setQrTarget({
              bookingId: createdBooking.id,
              ticketNumber: createdBooking.ticketNumber,
              guestName: createdBooking.guestName,
            });
          }}
          onClose={() => setBookingDraft(null)}
        />
      ) : null}

      {selectedSession ? (
        <SessionDetailModal
          session={selectedSession}
          booking={bookingMap.get(selectedSession.bookingId)}
          bookingSessions={selectedBookingSessions}
          rooms={activeRooms}
          openTime={openTime}
          closeTime={closeTime}
          clockOffsetMs={board.clockOffsetMs}
          onSelectSession={(id) => setSelectedSessionId(id)}
          onOpenQr={(target) => {
            setSelectedSessionId(null);
            setQrTarget(target);
          }}
          onClose={() => setSelectedSessionId(null)}
        />
      ) : null}

      {qrTarget ? (
        <BookingQrModal
          bookingId={qrTarget.bookingId}
          ticketNumber={qrTarget.ticketNumber}
          guestName={qrTarget.guestName}
          onClose={() => setQrTarget(null)}
        />
      ) : null}

      {board.latestUndoableEvent ? (
        <div
          className="undo-toast-bar"
          role="status"
          aria-live="polite"
          data-testid="queue-undo-bar"
        >
          <span>
            {t('queue:liveQueue.undoBanner', {
              action: t(`queue:liveQueue.eventActions.${board.latestUndoableEvent.action}`, {
                defaultValue: board.latestUndoableEvent.action,
              }),
              ticket: board.latestUndoableEvent.ticketNumber ?? '—',
            })}
          </span>
          <Button
            size="small"
            type="primary"
            loading={undoBusy}
            onClick={() => void handleUndoLatest()}
            data-testid="queue-undo-btn"
          >
            {t('queue:actions.undo')}
          </Button>
        </div>
      ) : null}
    </div>
  );
}
