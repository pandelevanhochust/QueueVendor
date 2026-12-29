'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api } from '@/lib/api';
import { formatVnd } from '@/lib/money';
import type { ExploreStudioCard } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { LanguageSwitcher } from '../LanguageSwitcher';

function BackIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M19 12H5m5-5-5 5 5 5"
        stroke="currentColor"
        strokeWidth="1.75"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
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

export function CinemaStudioShowcase({ listingId }: { listingId: string }) {
  const { t } = useTranslation(['booking', 'common']);
  const { language } = useLanguage();

  const [studio, setStudio] = useState<ExploreStudioCard | null>(null);
  const [activePhoto, setActivePhoto] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);

  useEffect(() => {
    let active = true;
    setLoading(true);
    api<ExploreStudioCard>(`/api/public/listings/${encodeURIComponent(listingId)}`)
      .then((r) => {
        if (!active) return;
        if (r.status === 404 || !r.ok || !r.data) {
          setNotFound(true);
          return;
        }
        setNotFound(false);
        setStudio(r.data);
        setActivePhoto(r.data.coverImageUrl ?? r.data.galleryUrls?.[0] ?? null);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [listingId]);

  if (loading) {
    return (
      <main className="cinema-stage cinema-stage--centered">
        <p className="cinema-status-copy" role="status">
          {t('common:status.loading')}
        </p>
      </main>
    );
  }

  if (notFound || !studio) {
    return (
      <main className="cinema-stage cinema-stage--centered" data-testid="explore-studio-not-found">
        <div className="cinema-unavailable-box">
          <h1>{t('booking:explore.unavailableTitle')}</h1>
          <p>{t('booking:explore.unavailableDesc')}</p>
          <Link href="/explore" className="cinema-btn-primary" style={{ marginTop: 16 }}>
            <BackIcon />
            <span>{t('booking:explore.backToDirectory')}</span>
          </Link>
        </div>
      </main>
    );
  }

  const allPhotos = [
    ...(studio.coverImageUrl ? [studio.coverImageUrl] : []),
    ...(studio.galleryUrls ?? []),
  ];

  return (
    <main className="cinema-stage" data-testid="cinema-studio-showcase">
      <div className="cinema-shell">
        <header className="cinema-topbar">
          <Link href="/explore" className="cinema-back-link">
            <BackIcon />
            <span>{t('booking:explore.backToDirectory')}</span>
          </Link>
          <div className="cinema-topbar-right">
            <LanguageSwitcher />
          </div>
        </header>

        <section className="cinema-showcase-hero">
          <div className="cinema-showcase-media">
            {activePhoto ? (
              // eslint-disable-next-line @next/next/no-img-element -- studio uploaded photo
              <img src={activePhoto} alt={studio.studioName} className="cinema-showcase-main-img" />
            ) : (
              <div className="cinema-poster-fallback cinema-showcase-main-img" aria-hidden="true">
                <span>{studio.studioName.charAt(0).toUpperCase()}</span>
              </div>
            )}

            {allPhotos.length > 1 ? (
              <div className="cinema-gallery-strip" role="group" aria-label={t('booking:explore.galleryAria')}>
                {allPhotos.map((url, idx) => (
                  <button
                    key={`${url}-${idx}`}
                    type="button"
                    className={`cinema-gallery-thumb ${activePhoto === url ? 'is-active' : ''}`}
                    aria-pressed={activePhoto === url}
                    aria-label={t('booking:explore.photoThumbAria', { index: idx + 1 })}
                    onClick={() => setActivePhoto(url)}
                  >
                    {/* eslint-disable-next-line @next/next/no-img-element -- studio uploaded gallery */}
                    <img src={url} alt="" />
                  </button>
                ))}
              </div>
            ) : null}
          </div>

          <div className="cinema-showcase-info">
            <h1 className="cinema-display-title">{studio.studioName}</h1>
            {studio.tagline ? <p className="cinema-hero-lead">{studio.tagline}</p> : null}

            <div className="cinema-showcase-facts">
              <div className="cinema-fact-row">
                <MapPinIcon />
                <span>
                  {[studio.address, studio.district, studio.city].filter(Boolean).join(', ')}
                </span>
              </div>
              <div className="cinema-fact-row cinema-tabular">
                <ClockIcon />
                <span>
                  {t('booking:explore.hoursLine', {
                    open: studio.openTime,
                    close: studio.closeTime,
                  })}
                </span>
              </div>
              {studio.startingPriceVnd != null ? (
                <div className="cinema-fact-row cinema-tabular">
                  <strong className="cinema-price-tag">
                    {t('booking:explore.fromPrice', {
                      price: formatVnd(studio.startingPriceVnd, language),
                    })}
                  </strong>
                </div>
              ) : null}
            </div>

            {studio.description ? (
              <p className="cinema-showcase-desc">{studio.description}</p>
            ) : null}

            {studio.onlineBookingEnabled && studio.bookingCode ? (
              <Link
                href={`/book/${encodeURIComponent(studio.bookingCode)}`}
                className="cinema-btn-primary cinema-btn-primary--lg"
                data-testid="explore-book-cta"
              >
                {t('booking:explore.bookAtStudio', { studio: studio.studioName })}
              </Link>
            ) : (
              <p className="cinema-status-copy">{t('booking:explore.counterOnly')}</p>
            )}
          </div>
        </section>

        <section className="cinema-showtimes-section" aria-labelledby="cinema-rooms-heading">
          <h2 id="cinema-rooms-heading" className="cinema-section-heading">
            {t('booking:explore.roomsShowtimesHeading')}
          </h2>

          <div className="cinema-room-list">
            {studio.rooms.map((room) => {
              const themeNames = Array.isArray(room.themes)
                ? room.themes.map((th) => (typeof th === 'string' ? th : th.name))
                : [];

              return (
                <article key={room.id} className="cinema-room-row">
                  <div className="cinema-room-meta">
                    <div className="cinema-room-head">
                      <h3>{room.name}</h3>
                      <span
                        className={`cinema-live-chip cinema-live-chip--inline ${room.liveQueueOpen ? 'is-open' : 'is-closed'}`}
                      >
                        <ClockIcon />
                        {room.liveQueueOpen
                          ? t('booking:explore.waitRangeShort', {
                              min: room.waitRangeMin,
                              max: room.waitRangeMax,
                            })
                          : t('booking:explore.liveClosedShort')}
                      </span>
                    </div>
                    {room.description ? <p className="cinema-room-desc">{room.description}</p> : null}
                    {themeNames.length > 0 ? (
                      <div className="cinema-theme-row">
                        {themeNames.map((name, idx) => (
                          <span key={`${room.id}-${name}-${idx}`} className="cinema-theme-chip">
                            {name}
                          </span>
                        ))}
                      </div>
                    ) : null}
                  </div>

                  <div className="cinema-showtime-col">
                    <span className="cinema-showtime-label">
                      {t('booking:explore.fixedShowtimesLabel')}
                    </span>
                    {room.offeredFixedStarts && room.offeredFixedStarts.length > 0 ? (
                      <div className="cinema-showtime-pills">
                        {room.offeredFixedStarts.map((slot) =>
                          studio.onlineBookingEnabled && studio.bookingCode ? (
                            <Link
                              key={slot}
                              href={`/book/${encodeURIComponent(studio.bookingCode)}`}
                              className="cinema-showtime-pill cinema-tabular"
                            >
                              {slot}
                            </Link>
                          ) : (
                            <span key={slot} className="cinema-showtime-pill cinema-tabular">
                              {slot}
                            </span>
                          ),
                        )}
                      </div>
                    ) : (
                      <span className="cinema-status-copy">{t('booking:explore.noFixedSlots')}</span>
                    )}
                  </div>
                </article>
              );
            })}
          </div>
        </section>
      </div>
    </main>
  );
}
