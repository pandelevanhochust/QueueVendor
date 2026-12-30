'use client';

import Link from 'next/link';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api } from '@/lib/api';
import { formatVnd } from '@/lib/money';
import type { ExploreDirectoryResponse, ExploreStudioCard } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { LanguageSwitcher } from '../LanguageSwitcher';

function SearchIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="11" cy="11" r="7" stroke="currentColor" strokeWidth="1.75" />
      <path d="m20 20-3.5-3.5" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" />
    </svg>
  );
}

function ClockIcon() {
  return (
    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="12" cy="12" r="9" stroke="currentColor" strokeWidth="1.75" />
      <path d="M12 7v5l3 2" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" />
    </svg>
  );
}

function MapPinIcon() {
  return (
    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 21s-7-5.6-7-11a7 7 0 1 1 14 0c0 5.4-7 11-7 11Z"
        stroke="currentColor"
        strokeWidth="1.75"
        strokeLinejoin="round"
      />
      <circle cx="12" cy="10" r="2.5" stroke="currentColor" strokeWidth="1.75" />
    </svg>
  );
}

function ArrowRightIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M5 12h14m-5-5 5 5-5 5"
        stroke="currentColor"
        strokeWidth="1.75"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

export function CinemaExploreDirectory() {
  const { t } = useTranslation(['booking', 'common']);
  const { language } = useLanguage();

  const [query, setQuery] = useState('');
  const [district, setDistrict] = useState('');
  const [districts, setDistricts] = useState<string[]>([]);
  const [studios, setStudios] = useState<ExploreStudioCard[]>([]);
  const [loading, setLoading] = useState(true);
  const [unavailable, setUnavailable] = useState(false);
  const reqSeqRef = useRef(0);

  const load = useCallback(async (q: string, dist: string) => {
    const seq = ++reqSeqRef.current;
    setLoading(true);
    try {
      const params = new URLSearchParams();
      if (q.trim()) params.set('q', q.trim());
      if (dist) params.set('district', dist);
      const qs = params.toString();
      const r = await api<ExploreDirectoryResponse>(`/api/public/listings${qs ? `?${qs}` : ''}`);
      if (seq !== reqSeqRef.current) return;
      if (r.status === 404) {
        setUnavailable(true);
        return;
      }
      if (!r.ok || !r.data) {
        setStudios([]);
        return;
      }
      setUnavailable(false);
      setDistricts(r.data.districts ?? []);
      setStudios(r.data.studios ?? []);
    } finally {
      if (seq === reqSeqRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    const id = setTimeout(() => void load(query, district), 180);
    return () => clearTimeout(id);
  }, [query, district, load]);

  if (unavailable) {
    return (
      <main className="cinema-stage cinema-stage--centered" data-testid="explore-unavailable">
        <div className="cinema-unavailable-box">
          <h1>{t('booking:explore.unavailableTitle')}</h1>
          <p>{t('booking:explore.unavailableDesc')}</p>
        </div>
      </main>
    );
  }

  return (
    <main className="cinema-stage" data-testid="cinema-explore-directory">
      <div className="cinema-shell">
        <header className="cinema-topbar">
          <Link href="/explore" className="cinema-brand">
            <span className="cinema-brand-dot" aria-hidden="true" />
            <span>{t('common:brand.name')}</span>
          </Link>
          <div className="cinema-topbar-right">
            <LanguageSwitcher />
          </div>
        </header>

        <section className="cinema-hero" aria-labelledby="cinema-explore-heading">
          <h1 id="cinema-explore-heading" className="cinema-display-title">
            {t('booking:explore.title')}
          </h1>
          <p className="cinema-hero-lead">{t('booking:explore.subtitle')}</p>

          <div className="cinema-controls">
            <label className="cinema-search-wrap" htmlFor="cinema-search-input">
              <SearchIcon />
              <input
                id="cinema-search-input"
                type="search"
                className="cinema-search-input"
                value={query}
                placeholder={t('booking:explore.searchPlaceholder')}
                onChange={(e) => setQuery(e.target.value)}
              />
            </label>

            {districts.length > 0 ? (
              <div
                className="cinema-filter-row"
                role="group"
                aria-label={t('booking:explore.districtFilterAria')}
              >
                <button
                  type="button"
                  className={`cinema-pill ${district === '' ? 'is-active' : ''}`}
                  aria-pressed={district === ''}
                  onClick={() => setDistrict('')}
                >
                  {t('booking:explore.allDistricts')}
                </button>
                {districts.map((d) => (
                  <button
                    key={d}
                    type="button"
                    className={`cinema-pill ${district === d ? 'is-active' : ''}`}
                    aria-pressed={district === d}
                    onClick={() => setDistrict(d)}
                  >
                    {d}
                  </button>
                ))}
              </div>
            ) : null}
          </div>
        </section>

        {loading ? (
          <p className="cinema-status-copy" role="status">
            {t('common:status.loading')}
          </p>
        ) : studios.length === 0 ? (
          <div className="cinema-empty">
            <h2>{t('booking:explore.emptyTitle')}</h2>
            <p>{t('booking:explore.emptyDesc')}</p>
          </div>
        ) : (
          <section className="cinema-poster-grid" aria-label={t('booking:explore.studiosListAria')}>
            {studios.map((s) => {
              const allThemes = s.rooms
                .flatMap((r) =>
                  Array.isArray(r.themes)
                    ? r.themes.map((th) => (typeof th === 'string' ? th : th.name))
                    : [],
                )
                .slice(0, 4);

              return (
                <article
                  key={s.id}
                  className="cinema-poster"
                  data-testid={`explore-studio-${s.id}`}
                >
                  <Link href={`/explore/${s.id}`} className="cinema-poster-media">
                    {s.coverImageUrl ? (
                      // eslint-disable-next-line @next/next/no-img-element -- studio uploaded cover
                      <img src={s.coverImageUrl} alt={s.studioName} />
                    ) : (
                      <div className="cinema-poster-fallback" aria-hidden="true">
                        <span>{s.studioName.charAt(0).toUpperCase()}</span>
                      </div>
                    )}
                    <span
                      className={`cinema-live-chip ${s.liveQueueOpen ? 'is-open' : 'is-closed'}`}
                    >
                      <ClockIcon />
                      {s.liveQueueOpen && s.shortestWaitMin != null && s.shortestWaitMax != null
                        ? t('booking:explore.waitRangeShort', {
                            min: s.shortestWaitMin,
                            max: s.shortestWaitMax,
                          })
                        : t('booking:explore.fixedOnlyShort')}
                    </span>
                  </Link>

                  <div className="cinema-poster-body">
                    <div className="cinema-poster-head">
                      <h2>
                        <Link href={`/explore/${s.id}`}>{s.studioName}</Link>
                      </h2>
                      {s.startingPriceVnd != null ? (
                        <span className="cinema-price-tag">
                          {t('booking:explore.fromPrice', {
                            price: formatVnd(s.startingPriceVnd, language),
                          })}
                        </span>
                      ) : null}
                    </div>

                    {s.tagline ? <p className="cinema-poster-tagline">{s.tagline}</p> : null}

                    <div className="cinema-poster-location">
                      <MapPinIcon />
                      <span>{[s.district, s.city].filter(Boolean).join(', ') || s.address}</span>
                      <span className="cinema-dot-sep" aria-hidden="true">
                        ·
                      </span>
                      <span className="cinema-tabular">
                        {s.openTime}–{s.closeTime}
                      </span>
                    </div>

                    {allThemes.length > 0 ? (
                      <div className="cinema-theme-row">
                        {allThemes.map((name, idx) => (
                          <span key={`${s.id}-${name}-${idx}`} className="cinema-theme-chip">
                            {name}
                          </span>
                        ))}
                      </div>
                    ) : null}

                    <div className="cinema-poster-footer">
                      <Link href={`/explore/${s.id}`} className="cinema-link-secondary">
                        {t('booking:explore.viewShowtimes')}
                      </Link>
                      {s.onlineBookingEnabled && s.bookingCode ? (
                        <Link
                          href={`/book/${encodeURIComponent(s.bookingCode)}`}
                          className="cinema-btn-primary"
                        >
                          <span>{t('booking:explore.bookNow')}</span>
                          <ArrowRightIcon />
                        </Link>
                      ) : null}
                    </div>
                  </div>
                </article>
              );
            })}
          </section>
        )}
      </div>
    </main>
  );
}
