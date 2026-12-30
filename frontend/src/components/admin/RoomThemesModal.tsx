'use client';

import { Button, Input, Modal, Popconfirm } from 'antd';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, apiUpload, translateApiError, type ApiResult } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { RoomTheme, StudioRoom } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

const IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
const MAX_IMAGE_MB = 5;

interface Props {
  room: StudioRoom;
  onClose: () => void;
}

/** Themes of one Room: a name and a preview image each. Every change is saved right away. */
export function RoomThemesModal({ room, onClose }: Props) {
  const { t } = useTranslation(['admin', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  const [newName, setNewName] = useState('');
  const [newImage, setNewImage] = useState<File | null>(null);
  const [fileInputKey, setFileInputKey] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const themes = room.themes ?? [];

  const imageProblem = (file: File): string | null => {
    if (!IMAGE_TYPES.includes(file.type)) return t('errors:IMAGE_TYPE_UNSUPPORTED');
    if (file.size > MAX_IMAGE_MB * 1024 * 1024) {
      return t('errors:IMAGE_TOO_LARGE', { maxMb: MAX_IMAGE_MB });
    }
    return null;
  };

  /** Runs the calls in order, stops at the first failure, then reloads what was saved. */
  const save = async (steps: () => Promise<ApiResult>, doneMessage: string): Promise<boolean> => {
    setError(null);
    setBusy(true);
    try {
      const r = await steps();
      if (r.status === 401) {
        auth.markExpired();
        return false;
      }
      await studio.refreshStudio();
      if (!r.ok) {
        setError(translateApiError(r));
        return false;
      }
      notify.success(doneMessage);
      return true;
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
      return false;
    } finally {
      setBusy(false);
    }
  };

  const handleAdd = async (e: FormEvent) => {
    e.preventDefault();
    const name = newName.trim();
    if (!name) {
      setError(t('errors:THEME_NAME_REQUIRED'));
      return;
    }
    const problem = newImage ? imageProblem(newImage) : null;
    if (problem) {
      setError(problem);
      return;
    }
    let created = false;
    await save(async () => {
      const r = await api<RoomTheme>(`/api/rooms/${room.id}/themes`, { body: { name } });
      created = r.ok;
      if (!r.ok || !newImage) return r;
      return apiUpload(`/api/themes/${r.data.id}/preview`, newImage);
    }, t('admin:themes.added', { name }));
    // The Theme exists even if its image failed, so do not offer to create it a second time.
    if (created) {
      setNewName('');
      setNewImage(null);
      setFileInputKey((k) => k + 1);
    }
  };

  const handleRename = (theme: RoomTheme, value: string) => {
    const name = value.trim();
    if (!name || name === theme.name) return;
    void save(
      () => api(`/api/themes/${theme.id}`, { method: 'PATCH', body: { name } }),
      t('admin:themes.saved', { name }),
    );
  };

  const handleImage = (theme: RoomTheme, file: File | undefined) => {
    if (!file) return;
    const problem = imageProblem(file);
    if (problem) {
      setError(problem);
      return;
    }
    void save(
      () => apiUpload(`/api/themes/${theme.id}/preview`, file),
      t('admin:themes.imageSaved', { name: theme.name }),
    );
  };

  const handleDelete = (theme: RoomTheme) =>
    save(
      () => api(`/api/themes/${theme.id}`, { method: 'DELETE' }),
      t('admin:themes.deleted', { name: theme.name }),
    );

  return (
    <Modal
      open
      centered
      width={640}
      title={t('admin:themes.title', { room: room.name })}
      footer={
        <Button className="touch-btn" onClick={onClose}>
          {t('common:actions.close')}
        </Button>
      }
      onCancel={onClose}
    >
      <p className="field-hint">{t('admin:themes.subtitle')}</p>
      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

      {themes.length === 0 ? (
        <p className="empty-inline-note">{t('admin:themes.empty')}</p>
      ) : (
        <ul className="theme-admin-list">
          {themes.map((theme) => (
            <li key={theme.id} className="theme-admin-item">
              {theme.previewUrl ? (
                // eslint-disable-next-line @next/next/no-img-element -- the bucket host is only known at runtime
                <img
                  src={theme.previewUrl}
                  alt={t('admin:themes.previewAlt', { name: theme.name })}
                  className="theme-admin-preview"
                />
              ) : (
                <span className="theme-admin-preview theme-thumb--empty">
                  {t('admin:themes.noImage')}
                </span>
              )}
              <div className="theme-admin-fields">
                <Input
                  key={theme.name}
                  defaultValue={theme.name}
                  maxLength={120}
                  aria-label={t('admin:themes.nameLabel')}
                  disabled={busy}
                  onBlur={(e) => handleRename(theme, e.target.value)}
                  onPressEnter={(e) => e.currentTarget.blur()}
                />
                <div className="theme-admin-actions">
                  <label className={`file-btn ${busy ? 'is-disabled' : ''}`}>
                    {theme.previewUrl
                      ? t('admin:themes.replaceImage')
                      : t('admin:themes.uploadImage')}
                    <input
                      type="file"
                      className="sr-only"
                      accept={IMAGE_TYPES.join(',')}
                      disabled={busy}
                      onChange={(e) => {
                        handleImage(theme, e.target.files?.[0]);
                        e.target.value = '';
                      }}
                    />
                  </label>
                  <Popconfirm
                    title={t('admin:themes.deleteConfirm', { name: theme.name })}
                    okText={t('common:actions.confirm')}
                    cancelText={t('common:actions.cancel')}
                    okButtonProps={{ danger: true }}
                    onConfirm={() => void handleDelete(theme)}
                  >
                    <Button danger className="touch-btn-sm" disabled={busy}>
                      {t('common:actions.delete')}
                    </Button>
                  </Popconfirm>
                </div>
              </div>
            </li>
          ))}
        </ul>
      )}

      <form className="theme-add-form" onSubmit={(e) => void handleAdd(e)} noValidate>
        <div className="auth-field">
          <label htmlFor="new-theme-name" className="auth-label">
            {t('admin:themes.newNameLabel')}
          </label>
          <Input
            id="new-theme-name"
            value={newName}
            maxLength={120}
            placeholder={t('admin:roomsHours.backdropPlaceholder')}
            onChange={(e) => setNewName(e.target.value)}
          />
        </div>
        <div className="auth-field">
          <label htmlFor="new-theme-image" className="auth-label">
            {t('admin:themes.newImageLabel')}
          </label>
          <input
            key={fileInputKey}
            id="new-theme-image"
            type="file"
            accept={IMAGE_TYPES.join(',')}
            onChange={(e) => setNewImage(e.target.files?.[0] ?? null)}
          />
          <p className="field-hint">{t('admin:themes.imageHint', { maxMb: MAX_IMAGE_MB })}</p>
        </div>
        <Button type="primary" htmlType="submit" className="touch-btn" loading={busy}>
          {t('admin:themes.add')}
        </Button>
      </form>
    </Modal>
  );
}
