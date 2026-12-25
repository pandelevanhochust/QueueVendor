'use client';

import { Button } from 'antd';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { StudioQuickSetup } from '../setup/StudioQuickSetup';

export function QueueBoardSection() {
  const { t } = useTranslation(['queue', 'admin', 'common']);
  const auth = useAuth();
  const studio = useStudio();
  const [setupInProgress, setSetupInProgress] = useState(false);

  const shouldAutoStartSetup =
    auth.isAdmin && !studio.quickSetupSkipped && studio.rooms.length === 0;

  useEffect(() => {
    if (shouldAutoStartSetup) {
      setSetupInProgress(true);
    }
  }, [shouldAutoStartSetup]);

  const showQuickSetup = auth.isAdmin && (shouldAutoStartSetup || setupInProgress);

  const openTime = studio.operatingDay?.openTime ?? auth.studio?.defaultOpenTime ?? '09:00';
  const closeTime = studio.operatingDay?.closeTime ?? auth.studio?.defaultCloseTime ?? '21:00';
  const nextTicket = studio.operatingDay?.nextTicketNumber ?? 1;

  const openRoomsAdmin = () => {
    studio.setAdminTab('rooms-hours');
    studio.setActiveSection('admin');
  };

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('queue:title')}</h1>
          <p>{t('queue:subtitle')}</p>
        </div>
        <div className="day-summary-pills">
          <span className="meta-pill">
            {t('queue:operatingDay.hoursLabel', { open: openTime, close: closeTime })}
          </span>
          <span className="meta-pill">
            {t('queue:operatingDay.nextTicket', { number: nextTicket })}
          </span>
        </div>
      </div>

      {showQuickSetup ? (
        <StudioQuickSetup
          onComplete={() => setSetupInProgress(false)}
          onSkip={() => {
            setSetupInProgress(false);
            studio.skipQuickSetup();
          }}
        />
      ) : studio.rooms.length === 0 ? (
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
      ) : studio.activeRooms.length === 0 ? (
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
        <section className="card" aria-labelledby="active-rooms-heading">
          <div className="cardhead">
            <div>
              <h2 id="active-rooms-heading">
                {t('queue:rooms.sectionTitle', { count: studio.activeRooms.length })}
              </h2>
              <div className="sub">{t('queue:operatingDay.cleanStart')}</div>
            </div>
            {auth.isAdmin ? (
              <Button className="touch-btn" onClick={openRoomsAdmin}>
                {t('queue:rooms.manageRooms')}
              </Button>
            ) : null}
          </div>

          <div className="flat-room-grid">
            {studio.activeRooms.map((room) => (
              <article key={room.id} className="flat-room-card">
                <div className="flat-room-card-top">
                  <h3>{room.name}</h3>
                  <span className="status-pill status-pill--active">
                    <span aria-hidden="true">●</span> {t('queue:rooms.available')}
                  </span>
                </div>
                {room.description ? <p className="flat-room-card-desc">{room.description}</p> : null}
                <div className="flat-room-card-meta">
                  <span className="meta-pill">
                    {t('queue:rooms.duration', { minutes: room.defaultDurationMinutes })}
                  </span>
                  {room.backdropTheme ? (
                    <span className="meta-pill">{room.backdropTheme}</span>
                  ) : null}
                </div>
              </article>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
