'use client';

import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import type { AdminTab } from '@/lib/types';
import { GuestPreview } from '../GuestPreview';
import { RoomsHoursPanel } from '../admin/RoomsHoursPanel';
import { TeamPanel } from '../admin/TeamPanel';

export function StudioAdminSection() {
  const { t } = useTranslation(['admin', 'common']);
  const auth = useAuth();
  const studio = useStudio();

  if (!auth.isAdmin) {
    return null;
  }

  const tabs: { id: AdminTab; label: string }[] = [
    { id: 'rooms-hours', label: t('admin:tabs.roomsHours') },
    { id: 'team', label: t('admin:tabs.team') },
    { id: 'reports', label: t('admin:tabs.reports') },
    { id: 'guest-preview', label: t('admin:tabs.guestPreview') },
  ];

  const studioName = studio.settings?.name ?? auth.studio?.name ?? t('common:brand.name');

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('admin:title')}</h1>
          <p>{t('admin:subtitle', { studio: studioName })}</p>
        </div>
      </div>

      <div className="admin-tablist" role="tablist" aria-label={t('admin:title')}>
        {tabs.map((tab) => {
          const selected = studio.adminTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              id={`admin-tab-${tab.id}`}
              aria-selected={selected}
              aria-controls={`admin-panel-${tab.id}`}
              className={`admin-tab-btn ${selected ? 'is-active' : ''}`}
              onClick={() => studio.setAdminTab(tab.id)}
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      <div
        role="tabpanel"
        id={`admin-panel-${studio.adminTab}`}
        aria-labelledby={`admin-tab-${studio.adminTab}`}
      >
        {studio.adminTab === 'rooms-hours' && <RoomsHoursPanel />}
        {studio.adminTab === 'team' && <TeamPanel />}
        {studio.adminTab === 'reports' && (
          <section className="card empty-state-card" aria-labelledby="reports-placeholder-heading">
            <h2 id="reports-placeholder-heading">{t('admin:placeholders.reportsTitle')}</h2>
            <p>{t('admin:placeholders.reportsDesc')}</p>
          </section>
        )}
        {studio.adminTab === 'guest-preview' && (
          <div className="guest-preview-admin-grid">
            <section className="card admin-card" aria-labelledby="guest-preview-heading">
              <div className="cardhead">
                <div>
                  <h2 id="guest-preview-heading">{t('admin:placeholders.guestPreviewTitle')}</h2>
                  <div className="sub">{t('admin:placeholders.guestPreviewDesc')}</div>
                </div>
              </div>
              <div className="admin-card-body">
                <GuestPreview />
              </div>
            </section>
            <aside className="card admin-card" aria-labelledby="guest-custom-slot-heading">
              <div className="cardhead">
                <div>
                  <h2 id="guest-custom-slot-heading">
                    {t('admin:placeholders.customizationSlotTitle')}
                  </h2>
                </div>
              </div>
              <div className="admin-card-body">
                <p className="empty-inline-note">{t('admin:placeholders.customizationSlotDesc')}</p>
              </div>
            </aside>
          </div>
        )}
      </div>
    </div>
  );
}
