'use client';

import { Button, Switch } from 'antd';
import { useCallback, useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { api, translateApiError } from '@/lib/api';
import { formatVnd } from '@/lib/money';
import { useNotify } from '@/lib/notify';
import type { ListingStatus, StudioListing } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';

const STATUS_BADGE: Record<ListingStatus, string> = {
  DRAFT: 'status-badge--waiting',
  SUBMITTED: 'status-badge--on-air',
  APPROVED: 'status-badge--available',
  REJECTED: 'status-badge--canceled',
  SUSPENDED: 'status-badge--remind',
};

export function ListingEditorPanel() {
  const { t } = useTranslation(['admin', 'common']);
  const { language } = useLanguage();
  const notify = useNotify();

  const [listing, setListing] = useState<StudioListing | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [uploading, setUploading] = useState<'cover' | 'gallery' | null>(null);
  const [togglingVis, setTogglingVis] = useState(false);

  const [tagline, setTagline] = useState('');
  const [address, setAddress] = useState('');
  const [district, setDistrict] = useState('');
  const [city, setCity] = useState('');
  const [description, setDescription] = useState('');

  const hydrate = (next: StudioListing) => {
    setListing(next);
    setTagline(next.tagline ?? '');
    setAddress(next.address ?? '');
    setDistrict(next.district ?? '');
    setCity(next.city ?? '');
    setDescription(next.description ?? '');
  };

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const r = await api<StudioListing>('/api/listing');
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      hydrate(r.data);
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const handleSave = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setSaving(true);
    try {
      const r = await api<StudioListing>('/api/listing', {
        method: 'PUT',
        body: { tagline, address, district, city, description },
      });
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      hydrate(r.data);
      notify.success(t('admin:listing.savedToast'));
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setSaving(false);
    }
  };

  const handleSubmitForReview = async () => {
    setError(null);
    setSubmitting(true);
    try {
      // Persist latest draft fields before submitting
      const saveRes = await api<StudioListing>('/api/listing', {
        method: 'PUT',
        body: { tagline, address, district, city, description },
      });
      if (!saveRes.ok) {
        setError(translateApiError(saveRes));
        return;
      }
      const r = await api<StudioListing>('/api/listing/submit', { method: 'POST', body: {} });
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      hydrate(r.data);
      notify.success(t('admin:listing.submittedToast'));
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setSubmitting(false);
    }
  };

  const handleToggleVisible = async (visible: boolean) => {
    setError(null);
    setTogglingVis(true);
    try {
      const r = await api<StudioListing>('/api/listing/visibility', {
        method: 'PATCH',
        body: { visible },
      });
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      hydrate(r.data);
      notify.success(
        visible ? t('admin:listing.visibleOnToast') : t('admin:listing.visibleOffToast'),
      );
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setTogglingVis(false);
    }
  };

  const handleUpload = async (slot: 'cover' | 'gallery', e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setError(null);
    setUploading(slot);
    try {
      const form = new FormData();
      form.append('slot', slot);
      form.append('file', file);
      const res = await fetch('/api/listing/images', {
        method: 'POST',
        body: form,
        credentials: 'same-origin',
      });
      const data = await res.json().catch(() => null);
      if (!res.ok || !data) {
        setError(translateApiError({ status: res.status, data }));
        return;
      }
      hydrate(data as StudioListing);
      notify.success(t('admin:listing.imageUploadedToast'));
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setUploading(null);
    }
  };

  const handleRemoveImage = async (slot: 'cover' | 'gallery', key?: string) => {
    setError(null);
    const qs = new URLSearchParams({ slot });
    if (key) qs.set('key', key);
    try {
      const r = await api<StudioListing>(`/api/listing/images?${qs.toString()}`, {
        method: 'DELETE',
      });
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      hydrate(r.data);
      notify.info(t('admin:listing.imageRemovedToast'));
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    }
  };

  if (loading && !listing) {
    return (
      <section className="card admin-card">
        <div className="admin-card-body">
          <p role="status">{t('common:status.loading')}</p>
        </div>
      </section>
    );
  }

  const status = listing?.status ?? 'DRAFT';
  const canSubmit = status === 'DRAFT' || status === 'REJECTED';
  const canToggleVisible = status === 'APPROVED';

  return (
    <div className="section-stack" data-testid="listing-editor-panel">
      <section className="card admin-card">
        <div className="cardhead">
          <div>
            <h2>{t('admin:listing.title')}</h2>
            <div className="sub">{t('admin:listing.subtitle')}</div>
          </div>
          <span className={`status-badge ${STATUS_BADGE[status]}`} data-testid="listing-status-badge">
            {t(`admin:listing.statuses.${status}`)}
          </span>
        </div>

        <div className="admin-card-body">
          {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

          {listing?.reviewNote && (status === 'REJECTED' || status === 'SUSPENDED') ? (
            <InlineAlert variant="warning" title={t('admin:listing.reviewNoteTitle')}>
              {listing.reviewNote}
            </InlineAlert>
          ) : null}

          <div className="listing-meta-strip">
            <span className="meta-pill">
              {t('admin:listing.roomsCount', { count: listing?.activeRoomCount ?? 0 })}
            </span>
            <span className="meta-pill">
              {listing?.startingPriceVnd != null
                ? t('admin:listing.startingFrom', {
                    price: formatVnd(listing.startingPriceVnd, language),
                  })
                : t('admin:listing.noPackagesYet')}
            </span>
            <div className="listing-visibility-control">
              <span>{t('admin:listing.visibilityLabel')}</span>
              <Switch
                checked={Boolean(listing?.visible)}
                disabled={!canToggleVisible || togglingVis}
                loading={togglingVis}
                onChange={(checked) => void handleToggleVisible(checked)}
                data-testid="listing-visibility-toggle"
              />
            </div>
          </div>

          <form onSubmit={(e) => void handleSave(e)} className="auth-form" style={{ marginTop: 16 }}>
            <div className="field-group">
              <label htmlFor="listing-tagline">{t('admin:listing.taglineLabel')}</label>
              <input
                id="listing-tagline"
                className="native-input"
                maxLength={160}
                value={tagline}
                placeholder={t('admin:listing.taglinePlaceholder')}
                onChange={(e) => setTagline(e.target.value)}
              />
            </div>

            <div className="booking-guest-grid">
              <div className="field-group">
                <label htmlFor="listing-address">{t('admin:listing.addressLabel')}</label>
                <input
                  id="listing-address"
                  className="native-input"
                  maxLength={240}
                  value={address}
                  placeholder={t('admin:listing.addressPlaceholder')}
                  onChange={(e) => setAddress(e.target.value)}
                />
              </div>
              <div className="field-group">
                <label htmlFor="listing-district">{t('admin:listing.districtLabel')}</label>
                <input
                  id="listing-district"
                  className="native-input"
                  maxLength={80}
                  value={district}
                  placeholder={t('admin:listing.districtPlaceholder')}
                  onChange={(e) => setDistrict(e.target.value)}
                />
              </div>
            </div>

            <div className="field-group">
              <label htmlFor="listing-city">{t('admin:listing.cityLabel')}</label>
              <input
                id="listing-city"
                className="native-input"
                maxLength={80}
                value={city}
                placeholder={t('admin:listing.cityPlaceholder')}
                onChange={(e) => setCity(e.target.value)}
              />
            </div>

            <div className="field-group">
              <label htmlFor="listing-description">{t('admin:listing.descriptionLabel')}</label>
              <textarea
                id="listing-description"
                className="guest-textarea"
                rows={4}
                maxLength={2000}
                value={description}
                placeholder={t('admin:listing.descriptionPlaceholder')}
                onChange={(e) => setDescription(e.target.value)}
              />
            </div>

            <div className="session-subpanel-actions" style={{ justifyContent: 'flex-start' }}>
              <Button type="primary" htmlType="submit" className="touch-btn" loading={saving}>
                {t('admin:listing.saveDraftBtn')}
              </Button>
              {canSubmit ? (
                <Button
                  className="touch-btn"
                  loading={submitting}
                  onClick={() => void handleSubmitForReview()}
                  data-testid="listing-submit-btn"
                >
                  {t('admin:listing.submitForReviewBtn')}
                </Button>
              ) : null}
            </div>
          </form>
        </div>
      </section>

      <section className="card admin-card">
        <div className="cardhead">
          <div>
            <h2>{t('admin:listing.photosTitle')}</h2>
            <div className="sub">{t('admin:listing.photosSubtitle')}</div>
          </div>
        </div>
        <div className="admin-card-body">
          <div className="listing-photo-section">
            <strong>{t('admin:listing.coverPhotoLabel')}</strong>
            {listing?.coverImageUrl ? (
              <div className="listing-cover-preview">
                {/* eslint-disable-next-line @next/next/no-img-element -- studio uploaded media */}
                <img src={listing.coverImageUrl} alt="" />
                <Button size="small" danger onClick={() => void handleRemoveImage('cover')}>
                  {t('common:actions.delete')}
                </Button>
              </div>
            ) : null}
            <label className="touch-btn listing-upload-label">
              {uploading === 'cover' ? t('common:status.loading') : t('admin:listing.uploadCoverBtn')}
              <input
                type="file"
                accept="image/jpeg,image/png,image/webp"
                hidden
                disabled={uploading !== null}
                onChange={(e) => void handleUpload('cover', e)}
              />
            </label>
          </div>

          <div className="listing-photo-section" style={{ marginTop: 18 }}>
            <strong>
              {t('admin:listing.galleryPhotosLabel', {
                count: listing?.gallery.length ?? 0,
              })}
            </strong>
            <div className="listing-gallery-grid">
              {(listing?.gallery ?? []).map((img) => (
                <div key={img.key} className="listing-gallery-tile">
                  {/* eslint-disable-next-line @next/next/no-img-element -- studio uploaded media */}
                  <img src={img.url} alt="" />
                  <Button
                    size="small"
                    danger
                    aria-label={t('common:actions.delete')}
                    onClick={() => void handleRemoveImage('gallery', img.key)}
                  >
                    ✕
                  </Button>
                </div>
              ))}
            </div>
            {(listing?.gallery.length ?? 0) < 4 ? (
              <label className="touch-btn listing-upload-label">
                {uploading === 'gallery'
                  ? t('common:status.loading')
                  : t('admin:listing.uploadGalleryBtn')}
                <input
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  hidden
                  disabled={uploading !== null}
                  onChange={(e) => void handleUpload('gallery', e)}
                />
              </label>
            ) : null}
          </div>
        </div>
      </section>
    </div>
  );
}
