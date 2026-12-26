'use client';

import { Button } from 'antd';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError } from '@/lib/api';
import type {
  GuestDirectoryRecord,
  GuestsDirectoryResponse,
  Rating,
  SessionStatus,
} from '@/lib/types';
import { GuestScreenPreviewPanel } from '../admin/GuestScreenPreviewPanel';
import { InlineAlert } from '../InlineAlert';
import { BookingQrModal } from '../queue/BookingQrModal';

function gmt7TodayIso(): string {
  try {
    return new Intl.DateTimeFormat('en-CA', {
      timeZone: 'Asia/Ho_Chi_Minh',
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    }).format(new Date());
  } catch {
    return new Date().toISOString().slice(0, 10);
  }
}

function shiftIsoDate(isoDate: string, deltaDays: number): string {
  const parts = isoDate.split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) return isoDate;
  const d = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2] + deltaDays));
  return d.toISOString().slice(0, 10);
}

const KNOWN_SOURCES = new Set(['social_media', 'friends', 'walk_in', 'other']);

function statusVisual(status: SessionStatus): { icon: string; cls: string; key: string } {
  switch (status) {
    case 'WAITING':
      return { icon: '◷', cls: 'status-badge--waiting', key: 'queue:statuses.waiting' };
    case 'ON_AIR':
      return { icon: '●', cls: 'status-badge--on-air', key: 'queue:statuses.onAir' };
    case 'REMIND':
      return { icon: '▲', cls: 'status-badge--remind', key: 'queue:statuses.remind' };
    case 'DONE':
      return { icon: '✓', cls: 'status-badge--done', key: 'queue:statuses.done' };
    case 'NO_SHOW':
      return { icon: '⊘', cls: 'status-badge--no-show', key: 'queue:statuses.noShow' };
    case 'CANCELED':
      return { icon: '✕', cls: 'status-badge--canceled', key: 'queue:statuses.canceled' };
  }
}

function ratingEmoji(rating: Rating | null): string {
  if (rating === 'happy') return '😁';
  if (rating === 'neutral') return '😐';
  if (rating === 'sad') return '😞';
  return '—';
}

export function GuestsFeedbackSection() {
  const { t } = useTranslation(['queue', 'guest', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();

  const today = studio.operatingDay?.dayDate || gmt7TodayIso();

  // Staff access to Guest Screen Preview without top-bar clutter or extra primary nav tabs
  const [staffPreviewOpen, setStaffPreviewOpen] = useState(false);

  // Filter form state
  const [fromDate, setFromDate] = useState<string>(today);
  const [toDate, setToDate] = useState<string>(today);
  const [searchInput, setSearchInput] = useState<string>('');
  const [ratingFilter, setRatingFilter] = useState<string>('');

  // Applied query params
  const [appliedFrom, setAppliedFrom] = useState<string>(today);
  const [appliedTo, setAppliedTo] = useState<string>(today);
  const [appliedQuery, setAppliedQuery] = useState<string>('');
  const [appliedRating, setAppliedRating] = useState<string>('');

  const [rangeError, setRangeError] = useState<string | null>(null);
  const [data, setData] = useState<GuestsDirectoryResponse | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string | null>(null);

  const [qrTarget, setQrTarget] = useState<{
    bookingId: number;
    ticketNumber: number;
    guestName: string;
  } | null>(null);

  const fetchGuests = useCallback(
    async (opts: { from: string; to: string; q: string; rating: string }) => {
      setLoading(true);
      setError(null);
      try {
        const qs = new URLSearchParams();
        if (auth.isAdmin) {
          if (opts.from) qs.set('from', opts.from);
          if (opts.to) qs.set('to', opts.to);
        }
        if (opts.q.trim()) qs.set('q', opts.q.trim());
        if (opts.rating) qs.set('rating', opts.rating);
        const queryStr = qs.toString();
        const url = queryStr ? `/api/guests?${queryStr}` : '/api/guests';
        const r = await api<GuestsDirectoryResponse>(url);
        if (r.status === 401) {
          auth.markExpired();
          return;
        }
        if (!r.ok || !r.data) {
          setError(translateApiError(r));
          return;
        }
        setData(r.data);
      } catch {
        setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
      } finally {
        setLoading(false);
      }
    },
    [auth],
  );

  useEffect(() => {
    void fetchGuests({
      from: appliedFrom,
      to: appliedTo,
      q: appliedQuery,
      rating: appliedRating,
    });
  }, [appliedFrom, appliedTo, appliedQuery, appliedRating, fetchGuests]);

  const handleFilterSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (auth.isAdmin && fromDate && toDate && fromDate > toDate) {
      setRangeError(t('errors:INVALID_DATE_RANGE'));
      return;
    }
    setRangeError(null);
    setAppliedFrom(auth.isAdmin ? fromDate : today);
    setAppliedTo(auth.isAdmin ? toDate : today);
    setAppliedQuery(searchInput.trim());
    setAppliedRating(ratingFilter);
  };

  const applyPreset = (daysBack: number) => {
    if (!auth.isAdmin) return;
    const end = today;
    const start = daysBack === 0 ? end : shiftIsoDate(end, -daysBack);
    setFromDate(start);
    setToDate(end);
    setRangeError(null);
    setAppliedFrom(start);
    setAppliedTo(end);
  };

  const handleClearFilters = () => {
    setSearchInput('');
    setRatingFilter('');
    setRangeError(null);
    setAppliedQuery('');
    setAppliedRating('');
    if (auth.isAdmin) {
      setFromDate(today);
      setToDate(today);
      setAppliedFrom(today);
      setAppliedTo(today);
    }
  };

  const hasActiveFilters = Boolean(appliedQuery || appliedRating);
  const guests: GuestDirectoryRecord[] = data?.guests ?? [];
  const effectiveToday = data?.today || today;

  const formatSource = (source: string | null) => {
    if (!source) return null;
    return KNOWN_SOURCES.has(source) ? t(`guest:survey.sources.${source}`) : source;
  };

  const formatRatingLabel = (rating: Rating | null) => {
    if (rating === 'happy') return t('queue:guestsSection.ratingHappy');
    if (rating === 'neutral') return t('queue:guestsSection.ratingNeutral');
    if (rating === 'sad') return t('queue:guestsSection.ratingSad');
    return t('queue:guestsSection.ratingUnrated');
  };

  return (
    <div className="section-stack" data-testid="guests-feedback-section">
      <div className="heading guests-heading-row">
        <div>
          <h1>{t('queue:guestsSection.title')}</h1>
          <p>
            {auth.isAdmin
              ? t('queue:guestsSection.subtitleAdmin')
              : t('queue:guestsSection.subtitleStaff')}
          </p>
        </div>

        {!auth.isAdmin ? (
          <div className="guests-heading-actions">
            <Button
              className="touch-btn"
              onClick={() => setStaffPreviewOpen((open) => !open)}
              data-testid="staff-guest-preview-toggle"
            >
              {staffPreviewOpen
                ? t('queue:guestsSection.backToDirectory')
                : t('queue:guestsSection.openGuestPreview')}
            </Button>
          </div>
        ) : null}
      </div>

      {!auth.isAdmin && staffPreviewOpen ? (
        <GuestScreenPreviewPanel showCustomizationSlot={false} />
      ) : (
        <>
          {/* Filter card */}
          <section className="card admin-card" aria-labelledby="guests-filter-heading">
            <div className="cardhead guests-filter-head">
              <div>
                <h2 id="guests-filter-heading">{t('queue:guestsSection.cardTitle')}</h2>
                <div className="sub">
                  {t('queue:guestsSection.resultsCount', { count: data?.totalCount ?? guests.length })}
                </div>
              </div>
              {!auth.isAdmin ? (
                <span
                  className="status-pill status-pill--info"
                  data-testid="guests-today-lock-badge"
                >
                  {t('queue:guestsSection.staffTodayLock', { date: effectiveToday })}
                </span>
              ) : null}
            </div>

            <div className="admin-card-body">
              <form
                className="directory-filter-form"
                onSubmit={handleFilterSubmit}
                noValidate
              >
                <div className="directory-search-row">
                  <div className="field-group directory-search-field">
                    <label htmlFor="guests-search-input">
                      {t('queue:guestsSection.searchLabel')}
                    </label>
                    <input
                      id="guests-search-input"
                      type="search"
                      className="native-input"
                      value={searchInput}
                      onChange={(e) => setSearchInput(e.target.value)}
                      placeholder={t('queue:guestsSection.searchPlaceholder')}
                      data-testid="guests-search-input"
                    />
                  </div>

                  <div className="field-group directory-rating-field">
                    <label htmlFor="guests-rating-filter">
                      {t('queue:guestsSection.ratingFilterLabel')}
                    </label>
                    <select
                      id="guests-rating-filter"
                      className="native-select"
                      value={ratingFilter}
                      onChange={(e) => {
                        const next = e.target.value;
                        setRatingFilter(next);
                        setAppliedRating(next);
                      }}
                      data-testid="guests-rating-filter"
                    >
                      <option value="">{t('queue:guestsSection.ratingAll')}</option>
                      <option value="happy">😁 {t('queue:guestsSection.ratingHappy')}</option>
                      <option value="neutral">😐 {t('queue:guestsSection.ratingNeutral')}</option>
                      <option value="sad">😞 {t('queue:guestsSection.ratingSad')}</option>
                      <option value="unrated">— {t('queue:guestsSection.ratingUnrated')}</option>
                    </select>
                  </div>

                  <div className="directory-filter-actions">
                    <Button
                      type="primary"
                      htmlType="submit"
                      className="touch-btn"
                      disabled={loading}
                      data-testid="guests-apply-filter-btn"
                    >
                      {t('queue:guestsSection.applyFilter')}
                    </Button>
                    {(hasActiveFilters ||
                      (auth.isAdmin && (appliedFrom !== today || appliedTo !== today))) ? (
                      <Button
                        htmlType="button"
                        className="touch-btn"
                        onClick={handleClearFilters}
                        data-testid="guests-clear-filter-btn"
                      >
                        {t('queue:guestsSection.clearFilters')}
                      </Button>
                    ) : null}
                  </div>
                </div>

                {auth.isAdmin ? (
                  <div className="directory-admin-dates">
                    <div className="directory-date-fields">
                      <div className="field-group">
                        <label htmlFor="guests-from-date">
                          {t('queue:guestsSection.fromDateLabel')}
                        </label>
                        <input
                          id="guests-from-date"
                          type="date"
                          className="native-input"
                          value={fromDate}
                          onChange={(e) => {
                            setFromDate(e.target.value);
                            setRangeError(null);
                          }}
                          data-testid="guests-from-date"
                        />
                      </div>

                      <div className="field-group">
                        <label htmlFor="guests-to-date">
                          {t('queue:guestsSection.toDateLabel')}
                        </label>
                        <input
                          id="guests-to-date"
                          type="date"
                          className="native-input"
                          value={toDate}
                          onChange={(e) => {
                            setToDate(e.target.value);
                            setRangeError(null);
                          }}
                          data-testid="guests-to-date"
                        />
                      </div>
                    </div>

                    <div
                      className="directory-presets"
                      role="group"
                      aria-label={t('queue:guestsSection.cardTitle')}
                    >
                      <button
                        type="button"
                        className={`preset-chip ${appliedFrom === today && appliedTo === today ? 'is-active' : ''}`}
                        onClick={() => applyPreset(0)}
                      >
                        {t('queue:guestsSection.presetToday')}
                      </button>
                      <button
                        type="button"
                        className={`preset-chip ${appliedFrom === shiftIsoDate(today, -6) && appliedTo === today ? 'is-active' : ''}`}
                        onClick={() => applyPreset(6)}
                      >
                        {t('queue:guestsSection.preset7d')}
                      </button>
                      <button
                        type="button"
                        className={`preset-chip ${appliedFrom === shiftIsoDate(today, -29) && appliedTo === today ? 'is-active' : ''}`}
                        onClick={() => applyPreset(29)}
                      >
                        {t('queue:guestsSection.preset30d')}
                      </button>
                    </div>
                  </div>
                ) : null}
              </form>

              {rangeError ? <InlineAlert variant="error">{rangeError}</InlineAlert> : null}
              {error ? (
                <InlineAlert
                  variant="error"
                  action={
                    <Button
                      className="touch-btn-sm"
                      onClick={() =>
                        void fetchGuests({
                          from: appliedFrom,
                          to: appliedTo,
                          q: appliedQuery,
                          rating: appliedRating,
                        })
                      }
                    >
                      {t('common:actions.retry')}
                    </Button>
                  }
                >
                  {error}
                </InlineAlert>
              ) : null}
            </div>
          </section>

          {/* Results */}
          {loading && !data ? (
            <section className="card empty-state-card" role="status">
              <p>{t('common:status.loading')}</p>
            </section>
          ) : guests.length === 0 && !error ? (
            <section className="card empty-state-card" data-testid="guests-empty-state">
              <h3>
                {hasActiveFilters
                  ? t('queue:guestsSection.emptyFilteredTitle')
                  : t('queue:guestsSection.emptyTitle')}
              </h3>
              <p>
                {hasActiveFilters
                  ? t('queue:guestsSection.emptyFilteredDesc')
                  : t('queue:guestsSection.emptyDesc')}
              </p>
              {hasActiveFilters ? (
                <Button className="touch-btn" onClick={handleClearFilters}>
                  {t('queue:guestsSection.clearFilters')}
                </Button>
              ) : null}
            </section>
          ) : guests.length > 0 ? (
            <section className="card admin-card" aria-label={t('queue:guestsSection.cardTitle')}>
              <div
                className="table-scroll-wrap"
                tabIndex={0}
                role="region"
                aria-label={t('queue:guestsSection.cardTitle')}
              >
                <table className="data-table guests-table" data-testid="guests-directory-table">
                  <thead>
                    <tr>
                      <th scope="col">{t('queue:guestsSection.colTicketDate')}</th>
                      <th scope="col">{t('queue:guestsSection.colGuest')}</th>
                      <th scope="col">{t('queue:guestsSection.colRooms')}</th>
                      <th scope="col">{t('queue:guestsSection.colSurvey')}</th>
                      <th scope="col">{t('queue:guestsSection.colFeedback')}</th>
                      <th scope="col">{t('queue:guestsSection.colQr')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {guests.map((row) => {
                      const srcLabel = formatSource(row.source);
                      const hasSurvey =
                        row.firstVisit !== null || Boolean(srcLabel) || Boolean(row.social);
                      return (
                        <tr key={row.bookingId} data-testid={`guest-row-${row.bookingId}`}>
                          <td>
                            <div className="guest-ticket-cell">
                              <strong className="guest-row-ticket">#{row.ticketNumber}</strong>
                              <span className="sub">{row.dayDate}</span>
                            </div>
                          </td>

                          <td>
                            <div className="guest-identity-cell">
                              <strong>{row.guestName}</strong>
                              {row.profileName && row.profileName !== row.guestName ? (
                                <span className="sub">
                                  {t('queue:guestsSection.profileNameHint', {
                                    name: row.profileName,
                                  })}
                                </span>
                              ) : null}
                              {row.staffNote ? (
                                <p className="guest-row-note">{row.staffNote}</p>
                              ) : null}
                            </div>
                          </td>

                          <td>
                            <div className="guest-rooms-cell">
                              <div className="guest-pills-wrap">
                                {row.roomsVisited.map((room) => (
                                  <span
                                    key={room.roomId}
                                    className={`meta-pill ${room.archived ? 'meta-pill--archived' : ''}`}
                                  >
                                    {room.name}
                                    {room.archived ? (
                                      <span
                                        className="archived-inline-tag"
                                        data-testid="guest-room-archived-badge"
                                      >
                                        {' '}
                                        · {t('queue:guestsSection.archivedRoomTag')}
                                      </span>
                                    ) : null}
                                  </span>
                                ))}
                              </div>
                              <div className="guest-pills-wrap">
                                {row.sessionStatuses.map((st, idx) => {
                                  const vis = statusVisual(st);
                                  return (
                                    <span
                                      key={`${row.bookingId}-st-${idx}`}
                                      className={`status-badge ${vis.cls}`}
                                    >
                                      <span aria-hidden="true">{vis.icon}</span> {t(vis.key)}
                                    </span>
                                  );
                                })}
                              </div>
                            </div>
                          </td>

                          <td>
                            {hasSurvey ? (
                              <div className="guest-survey-cell">
                                {row.firstVisit !== null ? (
                                  <span className="meta-pill">
                                    {row.firstVisit
                                      ? t('queue:guestsSection.firstVisitYes')
                                      : t('queue:guestsSection.firstVisitNo')}
                                  </span>
                                ) : null}
                                {srcLabel ? <span className="meta-pill">{srcLabel}</span> : null}
                                {row.social ? <span className="meta-pill">{row.social}</span> : null}
                              </div>
                            ) : (
                              <span className="sub">{t('queue:guestsSection.noSurvey')}</span>
                            )}
                          </td>

                          <td>
                            <div className="guest-feedback-cell">
                              <span
                                className={`guest-rating-chip ${row.rating ? `guest-rating-chip--${row.rating}` : ''}`}
                              >
                                <span aria-hidden="true">{ratingEmoji(row.rating)}</span>{' '}
                                {formatRatingLabel(row.rating)}
                              </span>
                              {row.feedback ? (
                                <p className="guest-row-feedback">{row.feedback}</p>
                              ) : (
                                <span className="sub">{t('queue:guestsSection.noFeedback')}</span>
                              )}
                            </div>
                          </td>

                          <td>
                            <div className="guest-qr-cell">
                              {row.isToday ? (
                                <Button
                                  className="touch-btn-sm"
                                  onClick={() =>
                                    setQrTarget({
                                      bookingId: row.bookingId,
                                      ticketNumber: row.ticketNumber,
                                      guestName: row.guestName,
                                    })
                                  }
                                  data-testid={`guest-row-qr-btn-${row.bookingId}`}
                                >
                                  {t('queue:guestsSection.openQrBtn')}
                                </Button>
                              ) : (
                                <span className="sub">
                                  {row.hasQrLink
                                    ? t('queue:guestsSection.hasQrBadge')
                                    : t('queue:guestsSection.qrPastDayHint')}
                                </span>
                              )}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>
          ) : null}
        </>
      )}

      {qrTarget ? (
        <BookingQrModal
          bookingId={qrTarget.bookingId}
          ticketNumber={qrTarget.ticketNumber}
          guestName={qrTarget.guestName}
          onClose={() => setQrTarget(null)}
        />
      ) : null}
    </div>
  );
}
