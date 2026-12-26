'use client';

import { Button, Spin } from 'antd';
import { useSearchParams } from 'next/navigation';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api, translateApiError } from '@/lib/api';
import type { GuestQrViewData, Rating } from '@/lib/types';
import { GuestQueueView, type GuestSurveyPayload } from './guest/GuestQueueView';
import { InlineAlert } from './InlineAlert';
import { LanguageSwitcher } from './LanguageSwitcher';

const POLL_MS = 4000;

type PageStatus = 'loading' | 'ready' | 'missing' | 'expired' | 'offline';

/**
 * Public mobile-first Guest queue screen: /guest?token=... (no login, no staff UI).
 * Polls every 4s in the foreground (pausing when document.hidden), preserves loaded state
 * across transient network drops with a manual Retry banner, and renders a friendly 410 expired screen.
 */
export function GuestPage() {
  const token = useSearchParams().get('token')?.trim() ?? '';
  const { t } = useTranslation(['guest', 'common']);

  const [data, setData] = useState<GuestQrViewData | null>(null);
  const [clockOffsetMs, setClockOffsetMs] = useState(0);
  const [status, setStatus] = useState<PageStatus>(token ? 'loading' : 'missing');
  const [errorDetail, setErrorDetail] = useState<string | null>(null);
  const [offline, setOffline] = useState(false);

  const hasLoadedRef = useRef(false);
  const statusRef = useRef<PageStatus>(status);
  statusRef.current = status;

  const load = useCallback(async () => {
    if (!token) {
      setStatus('missing');
      setErrorDetail(null);
      return;
    }
    try {
      const r = await api<GuestQrViewData>(`/api/guest/${encodeURIComponent(token)}`);
      if (r.status === 410) {
        setOffline(false);
        setErrorDetail(translateApiError(r, t('guest:expiredDescription')));
        setStatus('expired');
        return;
      }
      if (r.status === 404) {
        setOffline(false);
        setErrorDetail(translateApiError(r, t('guest:notFoundDescription')));
        setStatus('missing');
        return;
      }
      if (!r.ok || !r.data) {
        setOffline(true);
        if (!hasLoadedRef.current) {
          setStatus('offline');
        }
        return;
      }

      const parsedNow = Date.parse(r.data.serverNow);
      if (!Number.isNaN(parsedNow)) {
        setClockOffsetMs(parsedNow - Date.now());
      }
      hasLoadedRef.current = true;
      setData(r.data);
      setOffline(false);
      setErrorDetail(null);
      setStatus('ready');
    } catch {
      setOffline(true);
      if (!hasLoadedRef.current) {
        setStatus('offline');
      }
    }
  }, [token, t]);

  useEffect(() => {
    hasLoadedRef.current = false;
    setData(null);
    setOffline(false);
    setErrorDetail(null);
    setStatus(token ? 'loading' : 'missing');
    if (!token) return;
    void load();
  }, [token, load]);

  useEffect(() => {
    if (!token) return;
    let busy = false;
    const tick = async () => {
      if (busy || document.hidden) return;
      if (statusRef.current === 'expired' || statusRef.current === 'missing') return;
      busy = true;
      try {
        await load();
      } finally {
        busy = false;
      }
    };

    const timer = setInterval(() => void tick(), POLL_MS);
    const wake = () => {
      if (!document.hidden) void tick();
    };
    const onOffline = () => setOffline(true);

    document.addEventListener('visibilitychange', wake);
    window.addEventListener('focus', wake);
    window.addEventListener('online', wake);
    window.addEventListener('offline', onOffline);

    return () => {
      clearInterval(timer);
      document.removeEventListener('visibilitychange', wake);
      window.removeEventListener('focus', wake);
      window.removeEventListener('online', wake);
      window.removeEventListener('offline', onOffline);
    };
  }, [token, load]);

  const handleSubmitSurvey = useCallback(
    async (profile: GuestSurveyPayload) => {
      if (!token) return { ok: false, error: t('guest:notFoundDescription') };
      try {
        const r = await api(`/api/guest/${encodeURIComponent(token)}/profile`, {
          method: 'POST',
          body: { profile },
        });
        if (r.status === 410) {
          setErrorDetail(translateApiError(r, t('guest:expiredDescription')));
          setStatus('expired');
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r) };
        }
        setOffline(false);
        if (r.data?.survey) {
          setData((prev) => (prev ? { ...prev, survey: r.data.survey } : prev));
        }
        return { ok: true };
      } catch {
        setOffline(true);
        return { ok: false, error: t('guest:connectionLost') };
      }
    },
    [token, t],
  );

  const handleSubmitRating = useCallback(
    async (rating: Rating) => {
      if (!token) return { ok: false, error: t('guest:notFoundDescription') };
      try {
        const r = await api(`/api/guest/${encodeURIComponent(token)}/rating`, {
          method: 'POST',
          body: { rating },
        });
        if (r.status === 410) {
          setErrorDetail(translateApiError(r, t('guest:expiredDescription')));
          setStatus('expired');
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r) };
        }
        setOffline(false);
        setData((prev) => (prev ? { ...prev, rating } : prev));
        return { ok: true };
      } catch {
        setOffline(true);
        return { ok: false, error: t('guest:connectionLost') };
      }
    },
    [token, t],
  );

  const handleSubmitFeedback = useCallback(
    async (feedback: string) => {
      if (!token) return { ok: false, error: t('guest:notFoundDescription') };
      try {
        const r = await api(`/api/guest/${encodeURIComponent(token)}/feedback`, {
          method: 'POST',
          body: { feedback },
        });
        if (r.status === 410) {
          setErrorDetail(translateApiError(r, t('guest:expiredDescription')));
          setStatus('expired');
          return { ok: false, error: translateApiError(r) };
        }
        if (!r.ok) {
          return { ok: false, error: translateApiError(r) };
        }
        setOffline(false);
        const savedText = typeof r.data?.feedback === 'string' ? r.data.feedback : feedback;
        setData((prev) =>
          prev ? { ...prev, feedback: savedText, feedbackSubmitted: true } : prev,
        );
        return { ok: true };
      } catch {
        setOffline(true);
        return { ok: false, error: t('guest:connectionLost') };
      }
    },
    [token, t],
  );

  return (
    <main className="guest-page">
      <div className="guest-wrap">
        {status === 'ready' && data ? (
          <GuestQueueView
            data={data}
            clockOffsetMs={clockOffsetMs}
            offline={offline}
            onRetry={() => void load()}
            onSubmitSurvey={handleSubmitSurvey}
            onSubmitRating={handleSubmitRating}
            onSubmitFeedback={handleSubmitFeedback}
          />
        ) : (
          <>
            <header className="guest-header">
              <div className="guest-header-brand">
                <div className="guest-brand-eyebrow">
                  <span aria-hidden="true">❋</span> {t('common:brand.name')}
                </div>
                <h1 className="guest-studio-name">{t('guest:title')}</h1>
                <p className="guest-studio-subtitle">{t('guest:subtitle')}</p>
              </div>
              <div className="guest-header-lang">
                <LanguageSwitcher />
              </div>
            </header>

            {status === 'loading' ? (
              <div className="card guest-state-card" role="status" aria-live="polite">
                <Spin size="large" />
                <p className="guest-loading-text">{t('guest:loading')}</p>
              </div>
            ) : null}

            {status === 'offline' ? (
              <div data-testid="guest-offline-initial">
                <InlineAlert
                  variant="warning"
                  title={t('guest:connectionLostTitle')}
                  action={
                    <Button className="touch-btn-sm" onClick={() => void load()}>
                      {t('common:actions.retry')}
                    </Button>
                  }
                >
                  {t('guest:connectionLost')}
                </InlineAlert>
              </div>
            ) : null}

            {status === 'missing' ? (
              <div data-testid="guest-not-found-card">
                <InlineAlert variant="error" title={t('guest:notFoundTitle')}>
                  {errorDetail ?? t('guest:notFoundDescription')}
                </InlineAlert>
              </div>
            ) : null}

            {status === 'expired' ? (
              <section
                className="card guest-state-card guest-expired-card"
                aria-labelledby="guest-expired-heading"
                data-testid="guest-expired-card"
              >
                <div className="guest-expired-icon" aria-hidden="true">
                  ◷
                </div>
                <h2 id="guest-expired-heading">{t('guest:expiredTitle')}</h2>
                <p>{errorDetail ?? t('guest:expiredDescription')}</p>
              </section>
            ) : null}
          </>
        )}
      </div>
    </main>
  );
}
