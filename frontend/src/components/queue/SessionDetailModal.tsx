'use client';

import { Button } from 'antd';
import { useTranslation } from 'react-i18next';
import type { BoardBooking, BoardSession, SessionStatus } from '@/lib/types';
import { Frame } from '../Frame';
import { InlineAlert } from '../InlineAlert';

const STATUS_META: Record<SessionStatus, { key: string; icon: string; cls: string }> = {
  WAITING: { key: 'waiting', icon: '◷', cls: 'status-badge--waiting' },
  ON_AIR: { key: 'onAir', icon: '●', cls: 'status-badge--on-air' },
  REMIND: { key: 'remind', icon: '▲', cls: 'status-badge--remind' },
  DONE: { key: 'done', icon: '✓', cls: 'status-badge--done' },
  CANCELED: { key: 'canceled', icon: '✕', cls: 'status-badge--canceled' },
  NO_SHOW: { key: 'noShow', icon: '⊘', cls: 'status-badge--no-show' },
};

interface SessionDetailModalProps {
  session: BoardSession;
  booking: BoardBooking | undefined;
  bookingSessions: BoardSession[];
  onClose: () => void;
}

export function SessionDetailModal({
  session,
  booking,
  bookingSessions,
  onClose,
}: SessionDetailModalProps) {
  const { t } = useTranslation(['queue', 'common']);
  const ticket = booking?.ticketNumber ?? session.ticketNumber ?? 0;
  const guestName = booking?.guestName || session.guestName;
  const staffNote = booking?.staffNote || '';

  return (
    <Frame
      title={t('queue:sessionDetail.title', { ticket })}
      subtitle={`${guestName} · ${session.roomName} · ${session.scheduledStart}–${session.scheduledEnd} GMT+7`}
      onClose={onClose}
      width={540}
    >
      <div className="session-detail-stack">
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
        </div>

        <section aria-labelledby="itinerary-heading">
          <h3 id="itinerary-heading" className="session-itinerary-heading">
            {t('queue:sessionDetail.itineraryTitle', { count: bookingSessions.length })}
          </h3>
          <ol className="session-itinerary-list">
            {bookingSessions.map((item) => {
              const meta = STATUS_META[item.status] ?? STATUS_META.WAITING;
              const isSelected = item.id === session.id;
              return (
                <li
                  key={item.id}
                  className={`session-itinerary-item ${isSelected ? 'is-selected' : ''}`}
                >
                  <div className="session-itinerary-main">
                    <span className="session-itinerary-seq">
                      {item.sequenceOrder}/{bookingSessions.length}
                    </span>
                    <div>
                      <strong>{item.roomName}</strong>
                      <div className="sub">
                        {item.scheduledStart}–{item.scheduledEnd} ({item.durationMinutes}m)
                      </div>
                    </div>
                  </div>
                  <span className={`status-badge ${meta.cls}`}>
                    <span aria-hidden="true">{meta.icon}</span>
                    {t(`queue:statuses.${meta.key}`)}
                  </span>
                </li>
              );
            })}
          </ol>
        </section>

        <InlineAlert variant="info">{t('queue:sessionDetail.lifecycleNotice')}</InlineAlert>

        <div className="booking-modal-footer">
          <Button type="primary" className="touch-btn" onClick={onClose}>
            {t('common:actions.close')}
          </Button>
        </div>
      </div>
    </Frame>
  );
}
