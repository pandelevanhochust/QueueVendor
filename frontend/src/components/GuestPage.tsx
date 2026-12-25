'use client';

import { Button, Spin } from 'antd';
import { useSearchParams } from 'next/navigation';
import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { ActiveGuest, QueueOption } from '@/lib/types';
import { GuestCard } from './GuestCard';
import { GuestFlow } from './GuestFlow';
import { InlineAlert } from './InlineAlert';
import { LanguageSwitcher } from './LanguageSwitcher';

/** What a guest sees after scanning the QR code: /guest?token=… (no login, no staff UI). */
export function GuestPage() {
  const token = useSearchParams().get('token');
  const { t } = useTranslation(['guest', 'common']);
  const notify = useNotify();
  const [options, setOptions] = useState<QueueOption[]>([]);
  const [guest, setGuest] = useState<ActiveGuest | null>(null);
  const [status, setStatus] = useState<'loading' | 'ready' | 'missing' | 'expired'>(token ? 'loading' : 'missing');
  const [errorDetail, setErrorDetail] = useState<string | null>(null);
  const [offline, setOffline] = useState(false);

  const load = useCallback(async () => {
    if (!token) return;
    try {
      const r = await api(`/api/guest/${encodeURIComponent(token)}`);
      setOffline(false);
      if (r.status === 410) {
        setErrorDetail(translateApiError(r, t('guest:expiredDescription')));
        setStatus('expired');
        return;
      }
      if (r.status === 404) {
        setErrorDetail(translateApiError(r, t('guest:notFoundDescription')));
        setStatus('missing');
        return;
      }
      if (!r.ok) throw new Error();
      if (Array.isArray(r.data.options)) setOptions(r.data.options);
      setGuest((prev) => ({ ...(prev ?? {}), ...r.data.guest }) as ActiveGuest);
      setErrorDetail(null);
      setStatus('ready');
    } catch {
      setOffline(true);
      setStatus((s) => (s === 'ready' ? 'ready' : 'missing'));
    }
  }, [token, t]);

  useEffect(() => {
    void load();
    const timer = setInterval(() => void load(), 4000);
    return () => clearInterval(timer);
  }, [load]);

  return (
    <main className="guest-page">
      <div className="guest-wrap">
        <header className="heading">
          <div>
            <h1>{t('guest:title')}</h1>
            <p>{t('guest:subtitle')}</p>
          </div>
          <LanguageSwitcher />
        </header>
        {offline ? (
          <InlineAlert
            variant="warning"
            action={
              <Button size="small" onClick={() => void load()}>
                {t('common:actions.retry')}
              </Button>
            }
          >
            {t('guest:connectionLost')}
          </InlineAlert>
        ) : null}
        {status === 'loading' && (
          <div style={{ textAlign: 'center', padding: 60 }}>
            <Spin size="large" />
          </div>
        )}
        {status === 'missing' && (
          <InlineAlert variant="error" title={t('guest:notFoundTitle')}>
            {errorDetail ?? t('guest:notFoundDescription')}
          </InlineAlert>
        )}
        {status === 'expired' && (
          <InlineAlert variant="warning" title={t('guest:expiredTitle')}>
            {errorDetail ?? t('guest:expiredDescription')}
          </InlineAlert>
        )}
        {status === 'ready' && guest && (
          <GuestCard>
            <GuestFlow
              options={options}
              guest={guest}
              token={token}
              toast={(msg) => notify.info(msg)}
              startStep={4}
              onGuestChange={(patch) => setGuest((g) => (g ? { ...g, ...patch } : g))}
            />
          </GuestCard>
        )}
      </div>
    </main>
  );
}
