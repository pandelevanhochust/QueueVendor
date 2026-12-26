'use client';

import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import type { AdminTab } from '@/lib/types';
import { DailyReportsPanel } from '../admin/DailyReportsPanel';
import { GuestScreenPreviewPanel } from '../admin/GuestScreenPreviewPanel';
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
        {studio.adminTab === 'reports' && <DailyReportsPanel />}
        {studio.adminTab === 'guest-preview' && <GuestScreenPreviewPanel />}
      </div>
    </div>
  );
}
