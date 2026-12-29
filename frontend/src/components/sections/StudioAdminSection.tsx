'use client';

import { Button, Input, Modal } from 'antd';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { useNotify } from '@/lib/notify';
import type { AdminTab } from '@/lib/types';
import { DailyReportsPanel } from '../admin/DailyReportsPanel';
import { GuestScreenPreviewPanel } from '../admin/GuestScreenPreviewPanel';
import { ListingEditorPanel } from '../admin/ListingEditorPanel';
import { OnlineBookingPanel } from '../admin/OnlineBookingPanel';
import { RoomsHoursPanel } from '../admin/RoomsHoursPanel';
import { TeamPanel } from '../admin/TeamPanel';
import { InlineAlert } from '../InlineAlert';

export function StudioAdminSection() {
  const { t } = useTranslation(['admin', 'common']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  const [deleteModalOpen, setDeleteModalOpen] = useState(false);
  const [confirmStudioName, setConfirmStudioName] = useState('');
  const [deletingStudio, setDeletingStudio] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const tabs: { id: AdminTab; label: string }[] = auth.isAdmin
    ? [
        { id: 'rooms-hours', label: t('admin:tabs.roomsHours') },
        { id: 'online-booking', label: t('admin:tabs.onlineBooking') },
        ...(auth.isOwnerAdmin ? [{ id: 'listing' as AdminTab, label: t('admin:tabs.listing') }] : []),
        { id: 'team', label: t('admin:tabs.team') },
        { id: 'reports', label: t('admin:tabs.reports') },
        { id: 'guest-preview', label: t('admin:tabs.guestPreview') },
      ]
    : [{ id: 'guest-preview', label: t('admin:tabs.guestPreview') }];

  const activeTab: AdminTab = auth.isAdmin ? studio.adminTab : 'guest-preview';
  const studioName = studio.settings?.name ?? auth.studio?.name ?? t('common:brand.name');

  const handleDeleteStudio = async () => {
    if (deletingStudio) return;
    if (confirmStudioName.trim() !== studioName.trim()) {
      setDeleteError(t('admin:dangerZone.confirmMismatch', { studio: studioName }));
      return;
    }
    setDeleteError(null);
    setDeletingStudio(true);
    try {
      const err = await auth.deleteStudio();
      if (err) {
        setDeleteError(err);
        notify.error(err);
        return;
      }
      setDeleteModalOpen(false);
      notify.info(t('admin:dangerZone.deletedToast', { studio: studioName }));
    } finally {
      setDeletingStudio(false);
    }
  };

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('admin:title')}</h1>
          <p>
            {auth.isAdmin
              ? t('admin:subtitle', { studio: studioName })
              : t('admin:subtitleStaff', { studio: studioName })}
          </p>
        </div>
      </div>

      <div className="admin-tablist" role="tablist" aria-label={t('admin:title')}>
        {tabs.map((tab) => {
          const selected = activeTab === tab.id;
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
        id={`admin-panel-${activeTab}`}
        aria-labelledby={`admin-tab-${activeTab}`}
      >
        {auth.isAdmin && activeTab === 'rooms-hours' && <RoomsHoursPanel />}
        {auth.isAdmin && activeTab === 'online-booking' && <OnlineBookingPanel />}
        {auth.isOwnerAdmin && activeTab === 'listing' && <ListingEditorPanel />}
        {auth.isAdmin && activeTab === 'team' && <TeamPanel />}
        {auth.isAdmin && activeTab === 'reports' && <DailyReportsPanel />}
        {activeTab === 'guest-preview' && (
          <GuestScreenPreviewPanel showCustomizationSlot={auth.isAdmin} />
        )}
      </div>

      {auth.isOwnerAdmin && activeTab === 'rooms-hours' ? (
        <section
          className="card admin-card danger-zone-card"
          aria-labelledby="danger-zone-heading"
          data-testid="studio-danger-zone"
        >
          <div className="cardhead">
            <div>
              <h2 id="danger-zone-heading">{t('admin:dangerZone.title')}</h2>
              <div className="sub">{t('admin:dangerZone.subtitle')}</div>
            </div>
          </div>
          <div className="admin-card-body danger-zone-body">
            <div>
              <strong>{t('admin:dangerZone.deleteStudioTitle')}</strong>
              <p className="sub">{t('admin:dangerZone.deleteStudioDesc', { studio: studioName })}</p>
            </div>
            <div>
              <Button
                danger
                className="touch-btn"
                data-testid="delete-studio-open-btn"
                onClick={() => {
                  setConfirmStudioName('');
                  setDeleteError(null);
                  setDeleteModalOpen(true);
                }}
              >
                {t('admin:dangerZone.deleteStudioBtn')}
              </Button>
            </div>
          </div>
        </section>
      ) : null}

      <Modal
        open={deleteModalOpen}
        centered
        title={t('admin:dangerZone.modalTitle', { studio: studioName })}
        okText={t('admin:dangerZone.modalConfirmBtn')}
        cancelText={t('common:actions.cancel')}
        okButtonProps={{
          danger: true,
          disabled: deletingStudio || confirmStudioName.trim() !== studioName.trim(),
        }}
        confirmLoading={deletingStudio}
        onOk={() => void handleDeleteStudio()}
        onCancel={() => {
          setDeleteModalOpen(false);
          setDeleteError(null);
          setConfirmStudioName('');
        }}
      >
        <div className="auth-form">
          <InlineAlert variant="warning">
            {t('admin:dangerZone.modalWarning', { studio: studioName })}
          </InlineAlert>
          {deleteError ? <InlineAlert variant="error">{deleteError}</InlineAlert> : null}
          <div className="auth-field">
            <label htmlFor="confirm-delete-studio-name" className="auth-label">
              {t('admin:dangerZone.confirmLabel', { studio: studioName })}
            </label>
            <Input
              id="confirm-delete-studio-name"
              data-testid="delete-studio-confirm-input"
              value={confirmStudioName}
              placeholder={studioName}
              onChange={(e) => {
                setConfirmStudioName(e.target.value);
                setDeleteError(null);
              }}
            />
          </div>
        </div>
      </Modal>
    </div>
  );
}
