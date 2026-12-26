'use client';

import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import type { GuestQrViewData, StudioRoom } from '@/lib/types';
import { GuestQueueView } from '../guest/GuestQueueView';

export type PreviewStateKey = 'waiting' | 'upNext' | 'onAir' | 'remind' | 'finished' | 'chained';

const PREVIEW_STATES: PreviewStateKey[] = [
  'waiting',
  'upNext',
  'onAir',
  'remind',
  'finished',
  'chained',
];

function buildPreviewData(
  state: PreviewStateKey,
  studioName: string,
  dayDate: string,
  rooms: StudioRoom[],
  isVietnamese: boolean,
): GuestQrViewData {
  const firstRoom = rooms[0] ?? {
    id: 1,
    studioId: 1,
    name: isVietnamese ? 'Phòng Vườn' : 'Garden Room',
    description: isVietnamese
      ? 'Ánh sáng tự nhiên, phù hợp nhóm 1–4 khách'
      : 'Natural window light, fits 1–4 guests',
    backdropTheme: isVietnamese ? 'Xanh thực vật' : 'Botanical Green',
    defaultDurationMinutes: 10,
    active: true,
    displayOrder: 0,
  };
  const secondRoom = rooms[1] ?? {
    id: 2,
    studioId: 1,
    name: isVietnamese ? 'Phòng Retro' : 'Retro Room',
    description: isVietnamese
      ? 'Phông nền ấm áp phong cách film 90s'
      : 'Warm vintage backdrop inspired by 90s film',
    backdropTheme: isVietnamese ? 'Tông kem ấm' : 'Warm Cream Film',
    defaultDurationMinutes: 15,
    active: true,
    displayOrder: 1,
  };

  const nowMs = Date.now();
  const serverNow = new Date(nowMs).toISOString();
  const expiresAt = new Date(nowMs + 3 * 60 * 60 * 1000).toISOString();
  const sampleGuest = isVietnamese ? 'Minh Thư' : 'Minh Thu';

  const base = {
    token: 'preview-token',
    studioName,
    dayDate,
    serverNow,
    expiresAt,
    survey: {
      name: sampleGuest,
      firstVisit: true,
      source: 'social_media',
      social: 'Instagram',
      submitted: false,
    },
    rating: null as GuestQrViewData['rating'],
    feedback: '',
    feedbackSubmitted: false,
  };

  if (state === 'waiting') {
    return {
      ...base,
      booking: {
        id: 901,
        ticketNumber: 12,
        guestName: sampleGuest,
        overallStatus: 'WAITING',
        activeSessionId: 9001,
        allSessionsFinished: false,
        sessions: [
          {
            id: 9001,
            sequenceOrder: 1,
            roomId: firstRoom.id,
            roomName: firstRoom.name,
            roomDescription: firstRoom.description,
            roomBackdropTheme: firstRoom.backdropTheme,
            scheduledStart: '10:30',
            scheduledEnd: '10:40',
            durationMinutes: firstRoom.defaultDurationMinutes || 10,
            status: 'WAITING',
            startedAt: null,
            finishedAt: null,
            queuePosition: 2,
            estimatedWaitMinutes: 20,
          },
        ],
      },
    };
  }

  if (state === 'upNext') {
    return {
      ...base,
      booking: {
        id: 902,
        ticketNumber: 12,
        guestName: sampleGuest,
        overallStatus: 'WAITING',
        activeSessionId: 9002,
        allSessionsFinished: false,
        sessions: [
          {
            id: 9002,
            sequenceOrder: 1,
            roomId: firstRoom.id,
            roomName: firstRoom.name,
            roomDescription: firstRoom.description,
            roomBackdropTheme: firstRoom.backdropTheme,
            scheduledStart: '10:15',
            scheduledEnd: '10:25',
            durationMinutes: firstRoom.defaultDurationMinutes || 10,
            status: 'WAITING',
            startedAt: null,
            finishedAt: null,
            queuePosition: 0,
            estimatedWaitMinutes: 2,
          },
        ],
      },
    };
  }

  if (state === 'onAir') {
    const startedAt = new Date(nowMs - 3 * 60 * 1000).toISOString();
    return {
      ...base,
      booking: {
        id: 903,
        ticketNumber: 12,
        guestName: sampleGuest,
        overallStatus: 'ON_AIR',
        activeSessionId: 9003,
        allSessionsFinished: false,
        sessions: [
          {
            id: 9003,
            sequenceOrder: 1,
            roomId: firstRoom.id,
            roomName: firstRoom.name,
            roomDescription: firstRoom.description,
            roomBackdropTheme: firstRoom.backdropTheme,
            scheduledStart: '10:00',
            scheduledEnd: '10:10',
            durationMinutes: Math.max(10, firstRoom.defaultDurationMinutes || 10),
            status: 'ON_AIR',
            startedAt,
            finishedAt: null,
            queuePosition: 0,
            estimatedWaitMinutes: 0,
          },
        ],
      },
    };
  }

  if (state === 'remind') {
    const startedAt = new Date(nowMs - 11 * 60 * 1000).toISOString();
    return {
      ...base,
      booking: {
        id: 904,
        ticketNumber: 12,
        guestName: sampleGuest,
        overallStatus: 'REMIND',
        activeSessionId: 9004,
        allSessionsFinished: false,
        sessions: [
          {
            id: 9004,
            sequenceOrder: 1,
            roomId: firstRoom.id,
            roomName: firstRoom.name,
            roomDescription: firstRoom.description,
            roomBackdropTheme: firstRoom.backdropTheme,
            scheduledStart: '10:00',
            scheduledEnd: '10:10',
            durationMinutes: firstRoom.defaultDurationMinutes || 10,
            status: 'REMIND',
            startedAt,
            finishedAt: null,
            queuePosition: 0,
            estimatedWaitMinutes: 0,
          },
        ],
      },
    };
  }

  if (state === 'finished') {
    const startedAt = new Date(nowMs - 15 * 60 * 1000).toISOString();
    const finishedAt = new Date(nowMs - 5 * 60 * 1000).toISOString();
    return {
      ...base,
      booking: {
        id: 905,
        ticketNumber: 12,
        guestName: sampleGuest,
        overallStatus: 'DONE',
        activeSessionId: 9005,
        allSessionsFinished: true,
        sessions: [
          {
            id: 9005,
            sequenceOrder: 1,
            roomId: firstRoom.id,
            roomName: firstRoom.name,
            roomDescription: firstRoom.description,
            roomBackdropTheme: firstRoom.backdropTheme,
            scheduledStart: '10:00',
            scheduledEnd: '10:10',
            durationMinutes: firstRoom.defaultDurationMinutes || 10,
            status: 'DONE',
            startedAt,
            finishedAt,
            queuePosition: 0,
            estimatedWaitMinutes: 0,
          },
        ],
      },
    };
  }

  // chained (2-Room itinerary: Room 1 DONE -> Room 2 Next in line)
  const s1StartedAt = new Date(nowMs - 12 * 60 * 1000).toISOString();
  const s1FinishedAt = new Date(nowMs - 2 * 60 * 1000).toISOString();
  return {
    ...base,
    booking: {
      id: 906,
      ticketNumber: 12,
      guestName: sampleGuest,
      overallStatus: 'WAITING',
      activeSessionId: 9007,
      allSessionsFinished: false,
      sessions: [
        {
          id: 9006,
          sequenceOrder: 1,
          roomId: firstRoom.id,
          roomName: firstRoom.name,
          roomDescription: firstRoom.description,
          roomBackdropTheme: firstRoom.backdropTheme,
          scheduledStart: '10:00',
          scheduledEnd: '10:10',
          durationMinutes: firstRoom.defaultDurationMinutes || 10,
          status: 'DONE',
          startedAt: s1StartedAt,
          finishedAt: s1FinishedAt,
          queuePosition: 0,
          estimatedWaitMinutes: 0,
        },
        {
          id: 9007,
          sequenceOrder: 2,
          roomId: secondRoom.id,
          roomName: secondRoom.name,
          roomDescription: secondRoom.description,
          roomBackdropTheme: secondRoom.backdropTheme,
          scheduledStart: '10:10',
          scheduledEnd: '10:25',
          durationMinutes: secondRoom.defaultDurationMinutes || 15,
          status: 'WAITING',
          startedAt: null,
          finishedAt: null,
          queuePosition: 0,
          estimatedWaitMinutes: 3,
        },
      ],
    },
  };
}

export interface GuestScreenPreviewPanelProps {
  showCustomizationSlot?: boolean;
}

export function GuestScreenPreviewPanel({
  showCustomizationSlot = true,
}: GuestScreenPreviewPanelProps) {
  const { t, i18n } = useTranslation(['admin', 'common']);
  const auth = useAuth();
  const studio = useStudio();

  const [previewState, setPreviewState] = useState<PreviewStateKey>('waiting');

  const studioName = studio.settings?.name ?? auth.studio?.name ?? t('common:brand.name');
  const dayDate = studio.operatingDay?.dayDate ?? new Date().toISOString().slice(0, 10);
  const roomsForPreview = studio.activeRooms.length > 0 ? studio.activeRooms : studio.rooms;
  const isVi = (i18n.language || 'vi').startsWith('vi');

  const previewData = useMemo(
    () => buildPreviewData(previewState, studioName, dayDate, roomsForPreview, isVi),
    [previewState, studioName, dayDate, roomsForPreview, isVi],
  );

  return (
    <div
      className={showCustomizationSlot ? 'guest-preview-admin-grid' : 'guest-preview-single-grid'}
      data-testid="guest-screen-preview-panel"
    >
      <section className="card admin-card" aria-labelledby="guest-preview-heading">
        <div className="cardhead">
          <div>
            <h2 id="guest-preview-heading">{t('admin:guestPreview.title')}</h2>
            <div className="sub">{t('admin:guestPreview.subtitle')}</div>
          </div>
        </div>

        <div className="admin-card-body preview-panel-body">
          <div
            className="preview-state-switcher"
            role="group"
            aria-label={t('admin:guestPreview.stateGroupLabel')}
            data-testid="preview-state-switcher"
          >
            {PREVIEW_STATES.map((key) => {
              const selected = previewState === key;
              return (
                <button
                  key={key}
                  type="button"
                  className={`preview-state-btn ${selected ? 'is-active' : ''}`}
                  aria-pressed={selected}
                  data-testid={`preview-state-${key}`}
                  onClick={() => setPreviewState(key)}
                >
                  {t(`admin:guestPreview.states.${key}`)}
                </button>
              );
            })}
          </div>

          <div className="preview-device-stage">
            <div className="preview-device-frame" data-testid="preview-device-frame">
              <GuestQueueView
                key={previewState}
                data={previewData}
                previewMode={true}
                showLanguageSwitcher={false}
              />
            </div>
          </div>
        </div>
      </section>

      {showCustomizationSlot ? (
        <aside
          className="card admin-card preview-customization-slot"
          aria-labelledby="guest-custom-slot-heading"
          data-testid="guest-customization-slot"
        >
          <div className="cardhead">
            <div>
              <span className="status-pill status-pill--info">
                {t('admin:guestPreview.futureBadge')}
              </span>
              <h2 id="guest-custom-slot-heading" className="preview-slot-title">
                {t('admin:guestPreview.slotTitle')}
              </h2>
              <div className="sub">{t('admin:guestPreview.slotSubtitle')}</div>
            </div>
          </div>
          <div className="admin-card-body">
            <ul className="preview-slot-list">
              <li className="preview-slot-item">
                <div className="preview-slot-item-head">
                  <strong>{t('admin:guestPreview.slotItemBrandTitle')}</strong>
                  <span className="meta-pill">{t('admin:guestPreview.comingSoonTag')}</span>
                </div>
                <p>{t('admin:guestPreview.slotItemBrandDesc')}</p>
              </li>
              <li className="preview-slot-item">
                <div className="preview-slot-item-head">
                  <strong>{t('admin:guestPreview.slotItemCopyTitle')}</strong>
                  <span className="meta-pill">{t('admin:guestPreview.comingSoonTag')}</span>
                </div>
                <p>{t('admin:guestPreview.slotItemCopyDesc')}</p>
              </li>
              <li className="preview-slot-item">
                <div className="preview-slot-item-head">
                  <strong>{t('admin:guestPreview.slotItemSurveyTitle')}</strong>
                  <span className="meta-pill">{t('admin:guestPreview.comingSoonTag')}</span>
                </div>
                <p>{t('admin:guestPreview.slotItemSurveyDesc')}</p>
              </li>
            </ul>
          </div>
        </aside>
      ) : null}
    </div>
  );
}
