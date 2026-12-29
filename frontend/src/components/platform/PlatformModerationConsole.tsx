'use client';

import { Button, Input, Modal, Spin } from 'antd';
import { useRouter } from 'next/navigation';
import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { api, translateApiError } from '@/lib/api';
import { formatVnd } from '@/lib/money';
import { useNotify } from '@/lib/notify';
import type { ListingStatus, StudioListing } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';

type FilterStatus = 'ALL' | ListingStatus;

const FILTERS: FilterStatus[] = ['ALL', 'SUBMITTED', 'APPROVED', 'REJECTED', 'SUSPENDED', 'DRAFT'];

const STATUS_BADGE: Record<ListingStatus, string> = {
  DRAFT: 'status-badge--waiting',
  SUBMITTED: 'status-badge--on-air',
  APPROVED: 'status-badge--available',
  REJECTED: 'status-badge--canceled',
  SUSPENDED: 'status-badge--remind',
};

export function PlatformModerationConsole() {
  const { t } = useTranslation(['admin', 'common']);
  const { language } = useLanguage();
  const auth = useAuth();
  const notify = useNotify();
  const router = useRouter();

  const [filter, setFilter] = useState<FilterStatus>('ALL');
  const [listings, setListings] = useState<StudioListing[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [rejectTarget, setRejectTarget] = useState<StudioListing | null>(null);
  const [rejectNote, setRejectNote] = useState('');

  useEffect(() => {
    if (!auth.ready) return;
    if (!auth.isAuthed) {
      router.replace('/login');
    } else if (!auth.isPlatformAdmin) {
      router.replace('/queue');
    }
  }, [auth.ready, auth.isAuthed, auth.isPlatformAdmin, router]);

  const load = useCallback(async () => {
    if (!auth.isPlatformAdmin) return;
    setLoading(true);
    setError(null);
    try {
      const qs = filter === 'ALL' ? '' : `?status=${filter}`;
      const r = await api<{ listings: StudioListing[] }>(`/api/platform/listings${qs}`);
      if (r.status === 401) {
        auth.markExpired();
        return;
      }
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      setListings(r.data.listings ?? []);
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setLoading(false);
    }
  }, [auth, filter]);

  useEffect(() => {
    void load();
  }, [load]);

  const runReview = async (
    listing: StudioListing,
    action: 'APPROVE' | 'REJECT' | 'SUSPEND',
    reviewNote?: string,
  ) => {
    setBusyId(listing.id);
    setError(null);
    try {
      const r = await api<StudioListing>(`/api/platform/listings/${listing.id}/review`, {
        method: 'POST',
        body: { action, reviewNote },
      });
      if (!r.ok) {
        setError(translateApiError(r));
        return;
      }
      notify.success(t(`admin:platform.toast.${action}`, { studio: listing.studioName }));
      setRejectTarget(null);
      setRejectNote('');
      await load();
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setBusyId(null);
    }
  };

  if (!auth.ready || !auth.isPlatformAdmin) {
    return (
      <main style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
        <Spin size="large" />
      </main>
    );
  }

  return (
    <main className="platform-console-page" data-testid="platform-moderation-console">
      <header className="platform-console-header">
        <div>
          <span className="meta-pill">{t('admin:roles.PLATFORM_ADMIN')}</span>
          <h1>{t('admin:platform.title')}</h1>
          <p className="sub">{t('admin:platform.subtitle')}</p>
        </div>
        <div className="platform-header-actions">
          <LanguageSwitcher />
          <Button
            onClick={() => {
              void auth.logout().then(() => router.replace('/login'));
            }}
          >
            {t('common:actions.signOut')}
          </Button>
        </div>
      </header>

      <div className="admin-tablist" role="tablist" aria-label={t('admin:platform.filterAria')}>
        {FILTERS.map((st) => (
          <button
            key={st}
            type="button"
            role="tab"
            aria-selected={filter === st}
            className={`admin-tab-btn ${filter === st ? 'is-active' : ''}`}
            onClick={() => setFilter(st)}
          >
            {st === 'ALL' ? t('admin:platform.filterAll') : t(`admin:listing.statuses.${st}`)}
          </button>
        ))}
      </div>

      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

      {loading ? (
        <div className="card admin-card">
          <div className="admin-card-body">
            <p role="status">{t('common:status.loading')}</p>
          </div>
        </div>
      ) : listings.length === 0 ? (
        <div className="card admin-card">
          <div className="admin-card-body">
            <p className="sub">{t('admin:platform.empty')}</p>
          </div>
        </div>
      ) : (
        <div className="platform-listing-grid">
          {listings.map((item) => (
            <article key={item.id} className="card platform-listing-card" data-testid={`platform-listing-${item.id}`}>
              {item.coverImageUrl ? (
                // eslint-disable-next-line @next/next/no-img-element -- studio uploaded media
                <img src={item.coverImageUrl} alt="" className="platform-listing-cover" />
              ) : null}
              <div className="platform-listing-body">
                <div className="flat-room-card-top">
                  <div>
                    <h2>{item.studioName}</h2>
                    {item.tagline ? <p className="sub">{item.tagline}</p> : null}
                  </div>
                  <span className={`status-badge ${STATUS_BADGE[item.status]}`}>
                    {t(`admin:listing.statuses.${item.status}`)}
                  </span>
                </div>

                <p className="platform-listing-address">
                  {[item.address, item.district, item.city].filter(Boolean).join(', ') || '—'}
                </p>
                {item.description ? <p className="platform-listing-desc">{item.description}</p> : null}

                <div className="flat-room-card-meta">
                  <span className="meta-pill">
                    {t('admin:listing.roomsCount', { count: item.activeRoomCount })}
                  </span>
                  {item.startingPriceVnd != null ? (
                    <span className="meta-pill">
                      {t('admin:listing.startingFrom', {
                        price: formatVnd(item.startingPriceVnd, language),
                      })}
                    </span>
                  ) : null}
                  <span className="meta-pill">
                    {item.visible
                      ? t('admin:platform.visiblePublic')
                      : t('admin:platform.hiddenPublic')}
                  </span>
                </div>

                {item.reviewNote ? (
                  <p className="sub">
                    <strong>{t('admin:listing.reviewNoteTitle')}:</strong> {item.reviewNote}
                  </p>
                ) : null}

                <div className="platform-listing-actions">
                  {(item.status === 'SUBMITTED' || item.status === 'SUSPENDED') && (
                    <Button
                      type="primary"
                      loading={busyId === item.id}
                      disabled={busyId !== null}
                      onClick={() => void runReview(item, 'APPROVE')}
                      data-testid={`platform-approve-${item.id}`}
                    >
                      {t('admin:platform.approveBtn')}
                    </Button>
                  )}
                  {item.status === 'SUBMITTED' && (
                    <Button
                      danger
                      disabled={busyId !== null}
                      onClick={() => {
                        setRejectTarget(item);
                        setRejectNote('');
                      }}
                      data-testid={`platform-reject-${item.id}`}
                    >
                      {t('admin:platform.rejectBtn')}
                    </Button>
                  )}
                  {item.status === 'APPROVED' && (
                    <Button
                      danger
                      loading={busyId === item.id}
                      disabled={busyId !== null}
                      onClick={() => void runReview(item, 'SUSPEND')}
                      data-testid={`platform-suspend-${item.id}`}
                    >
                      {t('admin:platform.suspendBtn')}
                    </Button>
                  )}
                </div>
              </div>
            </article>
          ))}
        </div>
      )}

      <Modal
        open={rejectTarget !== null}
        centered
        title={t('admin:platform.rejectModalTitle', { studio: rejectTarget?.studioName ?? '' })}
        okText={t('admin:platform.rejectBtn')}
        cancelText={t('common:actions.cancel')}
        okButtonProps={{ danger: true, disabled: !rejectNote.trim() }}
        confirmLoading={busyId !== null}
        onOk={() =>
          rejectTarget && void runReview(rejectTarget, 'REJECT', rejectNote.trim())
        }
        onCancel={() => {
          setRejectTarget(null);
          setRejectNote('');
        }}
      >
        <Input.TextArea
          rows={4}
          maxLength={500}
          value={rejectNote}
          placeholder={t('admin:platform.rejectNotePlaceholder')}
          onChange={(e) => setRejectNote(e.target.value)}
        />
      </Modal>
    </main>
  );
}
