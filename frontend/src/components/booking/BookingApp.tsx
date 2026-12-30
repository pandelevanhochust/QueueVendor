'use client';

import { Button } from 'antd';
import { useRouter } from 'next/navigation';
import { useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { api, translateApiError } from '@/lib/api';
import { formatVnd } from '@/lib/money';
import type {
  BookingPackage,
  BookingType,
  PublicBookingResult,
  PublicCheckout,
  PublicRoom,
  PublicSlots,
  PublicStudio,
  PublicTheme,
} from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';
import { CheckoutStep } from './CheckoutStep';

type Step = 'phone' | 'room' | 'theme' | 'package' | 'time';

const REFRESH_MS = 20_000;
/** Refusals that mean the offered times are out of date. */
const STALE_SLOT_CODES = ['SLOT_CONFLICT', 'SLOT_HELD_ONLINE', 'SLOT_TOO_SOON', 'OUTSIDE_OPERATING_HOURS'];

const isPhone = (raw: string): boolean => {
  const s = raw.replace(/[\s().-]/g, '');
  return /^(0\d{9}|84\d{9}|\+[1-9]\d{7,14})$/.test(s);
};

const checkoutKey = (code: string) => `favori_checkout_${code}`;

/** Remembers an unpaid Checkout, because opening the bank app may make the phone reload this page. */
const savedCheckout = {
  read: (code: string): string | null => {
    try {
      return window.localStorage.getItem(checkoutKey(code));
    } catch {
      return null;
    }
  },
  write: (code: string, token: string | null) => {
    try {
      if (token) window.localStorage.setItem(checkoutKey(code), token);
      else window.localStorage.removeItem(checkoutKey(code));
    } catch {
      /* private mode: the guest only loses the resume shortcut */
    }
  },
};

export function BookingApp({ code }: { code: string }) {
  const { t } = useTranslation(['booking', 'common']);
  const { language } = useLanguage();
  const router = useRouter();
  const base = `/api/public/studios/${encodeURIComponent(code)}`;

  const [studio, setStudio] = useState<PublicStudio | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [step, setStep] = useState<Step>('phone');
  const [phone, setPhone] = useState('');
  const [guestName, setGuestName] = useState('');
  const [roomId, setRoomId] = useState<number | null>(null);
  const [themeId, setThemeId] = useState<number | null>(null);
  const [packageId, setPackageId] = useState<number | null>(null);
  const [bookingType, setBookingType] = useState<BookingType>('LIVE');
  const [slots, setSlots] = useState<PublicSlots | null>(null);
  const [start, setStart] = useState<string | null>(null);

  const [error, setError] = useState<string | null>(null);
  const [alternatives, setAlternatives] = useState<string[]>([]);
  const [submitting, setSubmitting] = useState(false);
  const [checkoutToken, setCheckoutToken] = useState<string | null>(null);
  const [resuming, setResuming] = useState(true);
  const headingRef = useRef<HTMLHeadingElement>(null);

  const openTicket = useCallback(
    (guestToken: string) => {
      savedCheckout.write(code, null);
      router.replace(`/guest?token=${encodeURIComponent(guestToken)}`);
    },
    [code, router],
  );

  const loadStudio = useCallback(async () => {
    try {
      const r = await api<PublicStudio>(base);
      if (!r.ok) {
        setLoadError(translateApiError(r));
        return;
      }
      setLoadError(null);
      setStudio(r.data);
    } catch {
      setLoadError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    }
  }, [base]);

  // Waiting counts change while the guest is choosing
  useEffect(() => {
    void loadStudio();
    const id = setInterval(() => {
      if (!document.hidden) void loadStudio();
    }, REFRESH_MS);
    return () => clearInterval(id);
  }, [loadStudio]);

  // Return to a payment that was in progress
  useEffect(() => {
    const token = savedCheckout.read(code);
    if (!token) {
      setResuming(false);
      return;
    }
    let active = true;
    api<PublicCheckout>(`/api/public/checkouts/${encodeURIComponent(token)}`)
      .then(async (r) => {
        if (!active) return;
        const status = r.ok ? r.data.status : null;
        if (status === 'OPEN' || status === 'AWAITING_VERIFICATION') setCheckoutToken(token);
        else if (status === 'COMPLETED' && r.data.guestToken) {
          openTicket(r.data.guestToken);
        } else if (r.ok || r.status === 404) savedCheckout.write(code, null);
      })
      .catch(() => undefined)
      .finally(() => {
        if (active) setResuming(false);
      });
    return () => {
      active = false;
    };
  }, [code, openTicket]);

  const goTo = (next: Step) => {
    setError(null);
    setStep(next);
    window.scrollTo({ top: 0 });
    requestAnimationFrame(() => headingRef.current?.focus());
  };

  const room = studio?.rooms?.find((r) => r.id === roomId) ?? null;
  const theme = room?.themes.find((th) => th.id === themeId) ?? null;
  const pack = studio?.packages?.find((p) => p.id === packageId) ?? null;
  const steps: Step[] =
    room && room.themes.length === 0
      ? ['phone', 'room', 'package', 'time']
      : ['phone', 'room', 'theme', 'package', 'time'];
  const stepIndex = steps.indexOf(step);

  const loadSlots = useCallback(
    async (forRoom: number, forPackage: number) => {
      setSlots(null);
      setStart(null);
      try {
        const r = await api<PublicSlots>(`${base}/slots?roomId=${forRoom}&packageId=${forPackage}`);
        if (r.ok) {
          setSlots(r.data);
          if (r.data.liveQueueOpen === false) {
            setBookingType('FIXED_TIME');
          }
        } else setError(translateApiError(r));
      } catch {
        setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
      }
    },
    [base],
  );

  const handlePhone = (e: FormEvent) => {
    e.preventDefault();
    if (!isPhone(phone)) {
      setError(t('booking:phone.invalid'));
      return;
    }
    goTo('room');
  };

  const chooseRoom = (next: PublicRoom) => {
    if (next.id !== roomId) setThemeId(null);
    setRoomId(next.id);
    goTo(next.themes.length > 0 ? 'theme' : 'package');
  };

  const chooseTheme = (next: PublicTheme) => {
    setThemeId(next.id);
    goTo('package');
  };

  const choosePackage = (next: BookingPackage) => {
    if (roomId === null) return;
    setPackageId(next.id);
    goTo('time');
    void loadSlots(roomId, next.id);
  };

  const handleBook = async () => {
    if (submitting || roomId === null || packageId === null) return;
    if (bookingType === 'FIXED_TIME' && !start) return;
    setError(null);
    setAlternatives([]);
    setSubmitting(true);
    try {
      const r = await api<PublicBookingResult & { code?: string; params?: { alternatives?: string[] } }>(`${base}/bookings`, {
        body: {
          guestPhone: phone.trim(),
          guestName: guestName.trim() || undefined,
          roomId,
          themeId,
          packageId,
          bookingType,
          scheduledStart: bookingType === 'FIXED_TIME' ? start : undefined,
        },
      });
      if (!r.ok) {
        const alts = Array.isArray(r.data?.params?.alternatives) ? r.data.params.alternatives : [];
        if (alts.length > 0) setAlternatives(alts);
        if (STALE_SLOT_CODES.includes(r.data?.code ?? '')) await loadSlots(roomId, packageId);
        setError(translateApiError(r));
        setSubmitting(false);
        return;
      }
      if (r.data.status === 'BOOKED' && r.data.guestToken) {
        // Stay busy until the ticket page replaces this one, so a second tap cannot book twice
        openTicket(r.data.guestToken);
        return;
      }
      if (r.data.checkoutToken) {
        savedCheckout.write(code, r.data.checkoutToken);
        setCheckoutToken(r.data.checkoutToken);
        window.scrollTo({ top: 0 });
      }
      setSubmitting(false);
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
      setSubmitting(false);
    }
  };

  const leaveCheckout = useCallback(() => {
    savedCheckout.write(code, null);
    setCheckoutToken(null);
    setError(null);
    void loadStudio();
    if (roomId !== null && packageId !== null) void loadSlots(roomId, packageId);
    else setStep('phone');
  }, [code, loadSlots, loadStudio, packageId, roomId]);

  const frame = (children: ReactNode) => (
    <main className="guest-page booking-page">
      <div className="guest-wrap booking-wrap">
        <header className="guest-header">
          <div className="guest-header-brand">
            <div className="guest-brand-eyebrow">
              <span aria-hidden="true">❋</span> {t('booking:eyebrow')}
            </div>
            <h1 className="guest-studio-name">{studio?.studioName ?? t('common:brand.name')}</h1>
          </div>
          <div className="guest-header-lang">
            <LanguageSwitcher />
          </div>
        </header>
        {children}
      </div>
    </main>
  );

  if (checkoutToken) {
    return frame(
      <CheckoutStep token={checkoutToken} onBooked={openTicket} onLeave={leaveCheckout} />,
    );
  }

  if (!studio || resuming) {
    return frame(
      loadError ? (
        <InlineAlert
          variant="error"
          action={
            <Button className="touch-btn-sm" onClick={() => void loadStudio()}>
              {t('common:actions.retry')}
            </Button>
          }
        >
          {loadError}
        </InlineAlert>
      ) : (
        <div className="card guest-state-card" role="status">
          <p className="guest-loading-text">{t('common:status.loading')}</p>
        </div>
      ),
    );
  }

  if (!studio.bookingOpen) {
    return frame(
      <div className="card guest-state-card">
        <h2 className="guest-section-title">{t('booking:closed.title')}</h2>
        <p className="guest-section-sub">{t('booking:closed.description')}</p>
      </div>,
    );
  }

  const waitingBadge = (count: number) => (
    <span className={`status-badge ${count === 0 ? 'status-badge--available' : 'status-badge--waiting'}`}>
      {count === 0 ? t('booking:waitingNone') : t('booking:waiting', { count })}
    </span>
  );

  const slotsByHour = new Map<string, PublicSlots['slots']>();
  for (const slot of slots?.slots ?? []) {
    const hour = slot.start.slice(0, 2);
    slotsByHour.set(hour, [...(slotsByHour.get(hour) ?? []), slot]);
  }
  const chosenSlot = slots?.slots.find((s) => s.start === start) ?? null;
  const needsPayment = Boolean(studio.paymentEnabled && pack && pack.priceVnd > 0);

  return frame(
    <section className="card booking-card" aria-labelledby="booking-step-heading">
      <div className="booking-progress">
        <span>{t('booking:stepOf', { current: stepIndex + 1, total: steps.length })}</span>
        <div className="booking-progress-bar" aria-hidden="true">
          {steps.map((s, i) => (
            <i key={s} className={i <= stepIndex ? 'is-done' : ''} />
          ))}
        </div>
      </div>

      <h2 id="booking-step-heading" ref={headingRef} tabIndex={-1} className="booking-step-title">
        {t(`booking:${step}.title`)}
      </h2>
      <p className="guest-section-sub">{t(`booking:${step}.subtitle`, { minutes: studio.leadMinutes })}</p>

      {error ? (
        <InlineAlert variant="error">
          {error}
          {alternatives.length > 0 ? (
            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', marginTop: 8 }}>
              {alternatives.map((alt) => (
                <Button
                  key={alt}
                  size="small"
                  onClick={() => {
                    setBookingType('FIXED_TIME');
                    setStart(alt);
                    setError(null);
                    setAlternatives([]);
                  }}
                >
                  {alt}
                </Button>
              ))}
            </div>
          ) : null}
        </InlineAlert>
      ) : null}
      {loadError ? <InlineAlert variant="warning">{loadError}</InlineAlert> : null}

      {step === 'phone' ? (
        <form className="booking-form" onSubmit={handlePhone} noValidate>
          <div className="field-group">
            <label htmlFor="booking-phone">{t('booking:phone.label')}</label>
            <input
              id="booking-phone"
              type="tel"
              inputMode="tel"
              autoComplete="tel"
              className="native-input"
              placeholder="0901 234 567"
              maxLength={24}
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
            />
          </div>
          <div className="field-group">
            <label htmlFor="booking-name">{t('booking:phone.nameLabel')}</label>
            <input
              id="booking-name"
              type="text"
              autoComplete="name"
              className="native-input"
              maxLength={120}
              value={guestName}
              onChange={(e) => setGuestName(e.target.value)}
            />
          </div>
          <Button type="primary" htmlType="submit" className="touch-btn booking-main-btn">
            {t('booking:continue')}
          </Button>
        </form>
      ) : null}

      {step === 'room' ? (
        <ul className="booking-options">
          {(studio.rooms ?? []).map((r) => {
            const cover = r.themes.find((th) => th.previewUrl)?.previewUrl;
            return (
              <li key={r.id}>
                <button
                  type="button"
                  className={`booking-option ${r.id === roomId ? 'is-selected' : ''}`}
                  disabled={r.nextStart === null && r.liveQueueOpen === false}
                  onClick={() => chooseRoom(r)}
                >
                  {cover ? (
                    // eslint-disable-next-line @next/next/no-img-element -- the bucket host is only known at runtime
                    <img src={cover} alt="" className="booking-option-thumb" />
                  ) : null}
                  <span className="booking-option-body">
                    <strong>{r.name}</strong>
                    {r.description ? <span>{r.description}</span> : null}
                    <span className="booking-option-meta">
                      {waitingBadge(r.waitingCount)}
                      {r.liveQueueOpen !== false && r.waitRangeMin != null && r.waitRangeMax != null ? (
                        <span>
                          {t('booking:room.waitRange', {
                            min: r.waitRangeMin,
                            max: r.waitRangeMax,
                          })}
                        </span>
                      ) : null}
                      <span>
                        {r.nextStart
                          ? t('booking:room.nextStart', { time: r.nextStart })
                          : r.liveQueueOpen === false
                            ? t('booking:room.full')
                            : t('booking:room.liveOnly')}
                      </span>
                    </span>
                  </span>
                </button>
              </li>
            );
          })}
        </ul>
      ) : null}

      {step === 'theme' && room ? (
        <ul className="booking-themes">
          {room.themes.map((th) => (
            <li key={th.id}>
              <button
                type="button"
                className={`booking-theme ${th.id === themeId ? 'is-selected' : ''}`}
                onClick={() => chooseTheme(th)}
              >
                {th.previewUrl ? (
                  // eslint-disable-next-line @next/next/no-img-element -- the bucket host is only known at runtime
                  <img src={th.previewUrl} alt="" className="booking-theme-img" />
                ) : (
                  <span className="booking-theme-img theme-thumb--empty" aria-hidden="true">
                    {th.name.charAt(0).toUpperCase()}
                  </span>
                )}
                <span className="booking-theme-body">
                  <strong>{th.name}</strong>
                  {waitingBadge(th.waitingCount)}
                </span>
              </button>
            </li>
          ))}
        </ul>
      ) : null}

      {step === 'package' && room ? (
        <ul className="booking-options">
          {(studio.packages ?? []).map((p) => (
            <li key={p.id}>
              <button
                type="button"
                className={`booking-option ${p.id === packageId ? 'is-selected' : ''}`}
                onClick={() => choosePackage(p)}
              >
                <span className="booking-option-body">
                  <strong>{p.name}</strong>
                  {p.description ? <span>{p.description}</span> : null}
                  <span>
                    {t('booking:package.meta', {
                      shoots: p.shootCount,
                      minutes: room.minutesByPackage[String(p.id)] ?? '',
                    })}
                  </span>
                </span>
                <strong className="booking-option-price">{formatVnd(p.priceVnd, language)}</strong>
              </button>
            </li>
          ))}
        </ul>
      ) : null}

      {step === 'time' && room && pack ? (
        <>
          <div
            className="booking-type-toggle"
            role="group"
            aria-label={t('booking:time.modeAria')}
            style={{ marginBottom: 14 }}
          >
            <button
              type="button"
              className={`booking-type-btn ${bookingType === 'LIVE' ? 'is-active' : ''}`}
              aria-pressed={bookingType === 'LIVE'}
              disabled={slots?.liveQueueOpen === false}
              onClick={() => {
                setError(null);
                setBookingType('LIVE');
              }}
            >
              {t('booking:time.liveMode')}
            </button>
            <button
              type="button"
              className={`booking-type-btn ${bookingType === 'FIXED_TIME' ? 'is-active' : ''}`}
              aria-pressed={bookingType === 'FIXED_TIME'}
              onClick={() => {
                setError(null);
                setBookingType('FIXED_TIME');
              }}
            >
              {t('booking:time.fixedMode')}
            </button>
          </div>

          {!slots && !error ? <p role="status">{t('common:status.loading')}</p> : null}

          {bookingType === 'LIVE' ? (
            <InlineAlert variant="info">
              {slots?.liveQueueOpen === false
                ? t('booking:time.liveClosed')
                : t('booking:time.liveEstimate', {
                    min: slots?.waitRangeMin ?? room.waitRangeMin ?? 0,
                    max: slots?.waitRangeMax ?? room.waitRangeMax ?? 5,
                  })}
            </InlineAlert>
          ) : (
            <>
              {slots && slots.slots.length === 0 ? (
                <InlineAlert variant="info">{t('booking:time.none')}</InlineAlert>
              ) : null}
              {Array.from(slotsByHour, ([hour, list]) => (
                <div key={hour} className="booking-hour" role="group" aria-label={`${hour}:00`}>
                  {list.map((slot) => (
                    <button
                      key={slot.start}
                      type="button"
                      className={`booking-slot ${slot.start === start ? 'is-selected' : ''}`}
                      aria-pressed={slot.start === start}
                      onClick={() => setStart(slot.start)}
                    >
                      {slot.start}
                    </button>
                  ))}
                </div>
              ))}
            </>
          )}

          <dl className="booking-summary">
            <div>
              <dt>{t('booking:summary.room')}</dt>
              <dd>
                {room.name}
                {theme ? ` · ${theme.name}` : ''}
              </dd>
            </div>
            <div>
              <dt>{t('booking:summary.package')}</dt>
              <dd>{pack.name}</dd>
            </div>
            <div>
              <dt>{t('booking:summary.time')}</dt>
              <dd>
                {bookingType === 'LIVE'
                  ? t('booking:time.liveSummary', {
                      min: slots?.waitRangeMin ?? room.waitRangeMin ?? 0,
                      max: slots?.waitRangeMax ?? room.waitRangeMax ?? 5,
                    })
                  : chosenSlot
                    ? `${chosenSlot.start}–${chosenSlot.end}`
                    : '—'}
              </dd>
            </div>
            <div>
              <dt>{t('booking:summary.price')}</dt>
              <dd>
                {formatVnd(pack.priceVnd, language)}
                {!needsPayment && pack.priceVnd > 0 ? ` · ${t('booking:summary.payAtStudio')}` : ''}
              </dd>
            </div>
          </dl>
          <Button
            type="primary"
            className="touch-btn booking-main-btn"
            disabled={
              bookingType === 'LIVE'
                ? slots?.liveQueueOpen === false
                : !start
            }
            loading={submitting}
            onClick={() => void handleBook()}
          >
            {needsPayment ? t('booking:time.toPayment') : t('booking:time.book')}
          </Button>
        </>
      ) : null}

      {stepIndex > 0 ? (
        <Button
          className="touch-btn"
          disabled={submitting}
          onClick={() => goTo(steps[stepIndex - 1])}
        >
          {t('common:actions.back')}
        </Button>
      ) : null}
    </section>,
  );
}
