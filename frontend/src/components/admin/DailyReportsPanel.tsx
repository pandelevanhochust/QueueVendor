'use client';

import { Button } from 'antd';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { AdminReportResponse } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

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

function parseFilename(contentDisposition: string | null, fallback: string): string {
  if (!contentDisposition) return fallback;
  const match = contentDisposition.match(/filename\*?=(?:UTF-8''|")?([^";]+)/i);
  if (!match || !match[1]) return fallback;
  return decodeURIComponent(match[1].replace(/"/g, '').trim()) || fallback;
}

const KNOWN_SOURCES = new Set(['social_media', 'friends', 'walk_in', 'other']);

export function DailyReportsPanel() {
  const { t } = useTranslation(['admin', 'guest', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  const today = studio.operatingDay?.dayDate || gmt7TodayIso();
  const [fromDate, setFromDate] = useState<string>(today);
  const [toDate, setToDate] = useState<string>(today);
  const [appliedFrom, setAppliedFrom] = useState<string>(today);
  const [appliedTo, setAppliedTo] = useState<string>(today);
  const [rangeError, setRangeError] = useState<string | null>(null);

  const [report, setReport] = useState<AdminReportResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [exporting, setExporting] = useState(false);

  const fetchReport = useCallback(
    async (from: string, to: string) => {
      setLoading(true);
      setError(null);
      try {
        const qs = new URLSearchParams();
        if (from) qs.set('from', from);
        if (to) qs.set('to', to);
        const r = await api<AdminReportResponse>(`/api/admin/reports?${qs.toString()}`);
        if (r.status === 401) {
          auth.markExpired();
          return;
        }
        if (!r.ok || !r.data) {
          setError(translateApiError(r));
          return;
        }
        setReport(r.data);
      } catch {
        setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
      } finally {
        setLoading(false);
      }
    },
    [auth],
  );

  useEffect(() => {
    void fetchReport(appliedFrom, appliedTo);
  }, [appliedFrom, appliedTo, fetchReport]);

  const handleApplyRange = (e: FormEvent) => {
    e.preventDefault();
    if (fromDate && toDate && fromDate > toDate) {
      setRangeError(t('errors:INVALID_DATE_RANGE'));
      return;
    }
    setRangeError(null);
    setAppliedFrom(fromDate);
    setAppliedTo(toDate);
  };

  const applyPreset = (daysBack: number) => {
    const end = today;
    const start = daysBack === 0 ? end : shiftIsoDate(end, -daysBack);
    setFromDate(start);
    setToDate(end);
    setRangeError(null);
    setAppliedFrom(start);
    setAppliedTo(end);
  };

  const handleExportCsv = async () => {
    if (exporting) return;
    if (fromDate && toDate && fromDate > toDate) {
      setRangeError(t('errors:INVALID_DATE_RANGE'));
      return;
    }
    setRangeError(null);
    const exportFrom = fromDate || appliedFrom;
    const exportTo = toDate || appliedTo;
    if (exportFrom !== appliedFrom) setAppliedFrom(exportFrom);
    if (exportTo !== appliedTo) setAppliedTo(exportTo);
    setExporting(true);
    try {
      const qs = new URLSearchParams();
      if (exportFrom) qs.set('from', exportFrom);
      if (exportTo) qs.set('to', exportTo);
      const res = await fetch(`/api/admin/reports/export.csv?${qs.toString()}`, {
        method: 'GET',
        credentials: 'same-origin',
        cache: 'no-store',
      });
      if (res.status === 401) {
        auth.markExpired();
        return;
      }
      if (!res.ok) {
        let data: unknown = null;
        try {
          data = await res.json();
        } catch {
          /* non-JSON */
        }
        notify.error(translateApiError({ status: res.status, data }));
        return;
      }
      const blob = await res.blob();
      const fallbackName =
        exportFrom === exportTo
          ? `favori-report-${exportFrom}.csv`
          : `favori-report-${exportFrom}_to_${exportTo}.csv`;
      const filename = parseFilename(res.headers.get('content-disposition'), fallbackName);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      notify.success(t('admin:reports.exportSuccess', { filename }));
    } catch {
      notify.error(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setExporting(false);
    }
  };

  const formatSourceLabel = (key: string) =>
    KNOWN_SOURCES.has(key) ? t(`guest:survey.sources.${key}`) : key;

  return (
    <div className="section-stack" data-testid="daily-reports-panel">
      {/* Date range filter & CSV export card */}
      <section className="card admin-card" aria-labelledby="reports-heading">
        <div className="cardhead reports-cardhead">
          <div>
            <h2 id="reports-heading">{t('admin:reports.title')}</h2>
            <div className="sub">{t('admin:reports.subtitle')}</div>
          </div>
          <div className="reports-head-actions">
            <Button
              type="primary"
              className="touch-btn"
              loading={exporting}
              disabled={exporting}
              onClick={() => void handleExportCsv()}
              data-testid="reports-export-csv-btn"
            >
              {t('admin:reports.exportCsv')}
            </Button>
          </div>
        </div>

        <div className="admin-card-body">
          <form className="directory-filter-form" onSubmit={handleApplyRange} noValidate>
            <div className="directory-date-fields">
              <div className="field-group">
                <label htmlFor="report-from-date">{t('admin:reports.fromDateLabel')}</label>
                <input
                  id="report-from-date"
                  type="date"
                  className="native-input"
                  value={fromDate}
                  onChange={(e) => {
                    setFromDate(e.target.value);
                    setRangeError(null);
                  }}
                />
              </div>

              <div className="field-group">
                <label htmlFor="report-to-date">{t('admin:reports.toDateLabel')}</label>
                <input
                  id="report-to-date"
                  type="date"
                  className="native-input"
                  value={toDate}
                  onChange={(e) => {
                    setToDate(e.target.value);
                    setRangeError(null);
                  }}
                />
              </div>

              <div className="directory-filter-actions">
                <Button htmlType="submit" className="touch-btn" disabled={loading}>
                  {t('admin:reports.refresh')}
                </Button>
              </div>
            </div>

            <div className="directory-presets" role="group" aria-label={t('admin:reports.title')}>
              <button
                type="button"
                className={`preset-chip ${appliedFrom === today && appliedTo === today ? 'is-active' : ''}`}
                onClick={() => applyPreset(0)}
              >
                {t('admin:reports.presetToday')}
              </button>
              <button
                type="button"
                className={`preset-chip ${appliedFrom === shiftIsoDate(today, -6) && appliedTo === today ? 'is-active' : ''}`}
                onClick={() => applyPreset(6)}
              >
                {t('admin:reports.preset7d')}
              </button>
              <button
                type="button"
                className={`preset-chip ${appliedFrom === shiftIsoDate(today, -29) && appliedTo === today ? 'is-active' : ''}`}
                onClick={() => applyPreset(29)}
              >
                {t('admin:reports.preset30d')}
              </button>
            </div>
          </form>

          {rangeError ? <InlineAlert variant="error">{rangeError}</InlineAlert> : null}
          {error ? (
            <InlineAlert
              variant="error"
              action={
                <Button
                  className="touch-btn-sm"
                  onClick={() => void fetchReport(appliedFrom, appliedTo)}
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

      {loading && !report ? (
        <section className="card empty-state-card" role="status">
          <p>{t('common:status.loading')}</p>
        </section>
      ) : null}

      {report ? (
        <>
          {/* Summary KPI cards */}
          <div className="reports-kpi-grid" data-testid="reports-kpi-grid">
            <article className="card report-kpi-card">
              <span className="report-kpi-label">{t('admin:reports.kpiBookings')}</span>
              <strong className="report-kpi-value" data-testid="kpi-bookings-total">
                {report.bookings.total}
              </strong>
              <span className="report-kpi-sub">
                {t('admin:reports.kpiBookingsSub', {
                  qr: report.bookings.withQrLink,
                  multi: report.bookings.multiSession,
                })}
              </span>
            </article>

            <article className="card report-kpi-card">
              <span className="report-kpi-label">{t('admin:reports.kpiSessions')}</span>
              <strong className="report-kpi-value" data-testid="kpi-sessions-done">
                {report.sessions.done} / {report.sessions.total}
              </strong>
              <span className="report-kpi-sub">
                {t('admin:reports.kpiSessionsSub', {
                  done: report.sessions.done,
                  total: report.sessions.total,
                  rate: report.sessions.completionRate,
                })}
              </span>
            </article>

            <article className="card report-kpi-card">
              <span className="report-kpi-label">{t('admin:reports.kpiMissed')}</span>
              <strong className="report-kpi-value" data-testid="kpi-sessions-missed">
                {report.sessions.canceled + report.sessions.noShow}
              </strong>
              <span className="report-kpi-sub">
                {t('admin:reports.kpiMissedSub', {
                  canceled: report.sessions.canceled,
                  noShow: report.sessions.noShow,
                })}
              </span>
            </article>

            <article className="card report-kpi-card">
              <span className="report-kpi-label">{t('admin:reports.kpiLive')}</span>
              <strong className="report-kpi-value" data-testid="kpi-sessions-live">
                {report.sessions.waiting + report.sessions.onAir + report.sessions.remind}
              </strong>
              <span className="report-kpi-sub">
                {t('admin:reports.kpiLiveSub', {
                  waiting: report.sessions.waiting,
                  onAir: report.sessions.onAir,
                  remind: report.sessions.remind,
                })}
              </span>
            </article>
          </div>

          {/* Room Utilization Table */}
          <section className="card admin-card" aria-labelledby="reports-rooms-heading">
            <div className="cardhead">
              <div>
                <h3 id="reports-rooms-heading">{t('admin:reports.roomsTitle')}</h3>
                <div className="sub">{t('admin:reports.roomsSubtitle')}</div>
              </div>
            </div>
            <div className="admin-card-body">
              {report.rooms.length === 0 ? (
                <p className="empty-inline-note">{t('admin:reports.roomsEmpty')}</p>
              ) : (
                <div
                  className="table-scroll-wrap"
                  tabIndex={0}
                  role="region"
                  aria-label={t('admin:reports.roomsTitle')}
                >
                  <table className="data-table" data-testid="reports-rooms-table">
                    <thead>
                      <tr>
                        <th scope="col">{t('admin:reports.colRoom')}</th>
                        <th scope="col">{t('admin:reports.colStatus')}</th>
                        <th scope="col">{t('admin:reports.colTotal')}</th>
                        <th scope="col">{t('admin:reports.colDone')}</th>
                        <th scope="col">{t('admin:reports.colCanceled')}</th>
                        <th scope="col">{t('admin:reports.colNoShow')}</th>
                        <th scope="col">{t('admin:reports.colLive')}</th>
                        <th scope="col">{t('admin:reports.colMinutes')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {report.rooms.map((room) => (
                        <tr key={room.roomId} data-testid={`report-room-row-${room.roomId}`}>
                          <td>
                            <strong>{room.name}</strong>
                            {room.backdropTheme ? (
                              <div className="sub">{room.backdropTheme}</div>
                            ) : null}
                          </td>
                          <td>
                            {room.archived ? (
                              <span
                                className="status-pill status-pill--neutral"
                                data-testid="report-room-archived-badge"
                              >
                                {t('admin:roomsHours.statusArchived')}
                              </span>
                            ) : (
                              <span className="status-pill status-pill--success">
                                {t('admin:roomsHours.statusActive')}
                              </span>
                            )}
                          </td>
                          <td>{room.totalSessions}</td>
                          <td>{room.done}</td>
                          <td>{room.canceled}</td>
                          <td>{room.noShow}</td>
                          <td>{room.waiting + room.onAir + room.remind}</td>
                          <td>{room.completedMinutes}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </section>

          {/* Ratings & Discovery Sources */}
          <section className="card admin-card" aria-labelledby="reports-ratings-heading">
            <div className="cardhead">
              <div>
                <h3 id="reports-ratings-heading">{t('admin:reports.ratingsTitle')}</h3>
                <div className="sub">
                  {t('admin:reports.ratingsSubtitle')} ·{' '}
                  {t('admin:reports.ratedCount', { rated: report.ratings.ratedTotal })}
                </div>
              </div>
            </div>
            <div className="admin-card-body">
              <div className="report-ratings-grid" data-testid="reports-ratings-grid">
                <div className="report-rating-box">
                  <span aria-hidden="true" className="report-rating-emoji">
                    😁
                  </span>
                  <strong>{report.ratings.happy}</strong>
                  <span>{t('admin:reports.ratingHappy')}</span>
                </div>
                <div className="report-rating-box">
                  <span aria-hidden="true" className="report-rating-emoji">
                    😐
                  </span>
                  <strong>{report.ratings.neutral}</strong>
                  <span>{t('admin:reports.ratingNeutral')}</span>
                </div>
                <div className="report-rating-box">
                  <span aria-hidden="true" className="report-rating-emoji">
                    😞
                  </span>
                  <strong>{report.ratings.sad}</strong>
                  <span>{t('admin:reports.ratingSad')}</span>
                </div>
                <div className="report-rating-box">
                  <span aria-hidden="true" className="report-rating-emoji">
                    —
                  </span>
                  <strong>{report.ratings.unrated}</strong>
                  <span>{t('admin:reports.ratingUnrated')}</span>
                </div>
              </div>

              <div className="report-sources-columns">
                <div>
                  <h4 className="report-subhead">{t('admin:reports.sourcesHeading')}</h4>
                  {report.sources.length === 0 ? (
                    <p className="empty-inline-note">{t('admin:reports.sourcesEmpty')}</p>
                  ) : (
                    <ul className="report-pill-list" data-testid="reports-sources-list">
                      {report.sources.map((src) => (
                        <li key={src.key} className="report-count-pill">
                          <span>{formatSourceLabel(src.key)}</span>
                          <strong>{src.count}</strong>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                <div>
                  <h4 className="report-subhead">{t('admin:reports.firstVisitHeading')}</h4>
                  <ul className="report-pill-list">
                    <li className="report-count-pill">
                      <span>{t('admin:reports.firstVisitYes', { count: report.firstVisit.yes })}</span>
                    </li>
                    <li className="report-count-pill">
                      <span>{t('admin:reports.firstVisitNo', { count: report.firstVisit.no })}</span>
                    </li>
                    <li className="report-count-pill">
                      <span>
                        {t('admin:reports.firstVisitUnknown', { count: report.firstVisit.unknown })}
                      </span>
                    </li>
                  </ul>
                  {report.socials.length > 0 ? (
                    <>
                      <h4 className="report-subhead">{t('admin:reports.socialsHeading')}</h4>
                      <ul className="report-pill-list">
                        {report.socials.map((soc) => (
                          <li key={soc.key} className="report-count-pill">
                            <span>{soc.key}</span>
                            <strong>{soc.count}</strong>
                          </li>
                        ))}
                      </ul>
                    </>
                  ) : null}
                </div>
              </div>
            </div>
          </section>

          {/* Staff Shift Hours Table */}
          <section className="card admin-card" aria-labelledby="reports-shifts-heading">
            <div className="cardhead">
              <div>
                <h3 id="reports-shifts-heading">{t('admin:reports.shiftsTitle')}</h3>
                <div className="sub">{t('admin:reports.shiftsSubtitle')}</div>
              </div>
            </div>
            <div className="admin-card-body">
              {report.staffShifts.length === 0 ? (
                <p className="empty-inline-note">{t('admin:reports.shiftsEmpty')}</p>
              ) : (
                <div
                  className="table-scroll-wrap"
                  tabIndex={0}
                  role="region"
                  aria-label={t('admin:reports.shiftsTitle')}
                >
                  <table className="data-table" data-testid="reports-shifts-table">
                    <thead>
                      <tr>
                        <th scope="col">{t('admin:reports.colStaff')}</th>
                        <th scope="col">{t('admin:reports.colRole')}</th>
                        <th scope="col">{t('admin:reports.colDays')}</th>
                        <th scope="col">{t('admin:reports.colHours')}</th>
                        <th scope="col">{t('admin:reports.colEvents')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {report.staffShifts.map((member, idx) => (
                        <tr
                          key={member.accountId ?? `former-${member.displayName}-${idx}`}
                          data-testid={`report-shift-row-${member.accountId ?? idx}`}
                        >
                          <td>
                            <div className="report-staff-name">
                              <strong>{member.displayName}</strong>
                              {member.currentlyOnDuty ? (
                                <span className="status-pill status-pill--success">
                                  {t('admin:reports.onDutyTag')}
                                </span>
                              ) : null}
                            </div>
                          </td>
                          <td>{t(`admin:roles.${member.role}`)}</td>
                          <td>{member.daysWorked}</td>
                          <td>
                            {t('admin:reports.hoursFormat', {
                              hours: member.workedHours,
                              minutes: member.workedMinutes,
                            })}
                          </td>
                          <td>{member.shiftEventsCount}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </section>
        </>
      ) : null}
    </div>
  );
}
