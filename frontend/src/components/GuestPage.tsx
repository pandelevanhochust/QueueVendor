'use client';

import { App, Result, Spin } from 'antd';
import { useSearchParams } from 'next/navigation';
import { useCallback, useEffect, useState } from 'react';
import { api } from '@/lib/api';
import type { ActiveGuest, QueueOption } from '@/lib/types';
import { GuestCard } from './GuestCard';
import { GuestFlow } from './GuestFlow';

/** What a guest sees after scanning the QR code: /guest?token=… (no login, no staff UI). */
export function GuestPage() {
  const token = useSearchParams().get('token');
  const { message } = App.useApp();
  const [options, setOptions] = useState<QueueOption[]>([]);
  const [guest, setGuest] = useState<ActiveGuest | null>(null);
  const [status, setStatus] = useState<'loading' | 'ready' | 'missing'>(token ? 'loading' : 'missing');

  const load = useCallback(async () => {
    if (!token) return;
    try {
      const r = await api(`/api/guest/${encodeURIComponent(token)}`);
      if (r.status === 404) {
        setStatus('missing');
        return;
      }
      if (!r.ok) throw new Error();
      if (Array.isArray(r.data.options)) setOptions(r.data.options);
      setGuest((prev) => ({ ...(prev ?? {}), ...r.data.guest }) as ActiveGuest);
      setStatus('ready');
    } catch {
      // a brief network blip should not wipe the page once it has loaded
      setStatus((s) => (s === 'ready' ? 'ready' : 'missing'));
    }
  }, [token]);

  useEffect(() => {
    void load();
    const t = setInterval(() => void load(), 4000);
    return () => clearInterval(t);
  }, [load]);

  return (
    <div className="guest-page">
      <div className="guest-wrap">
        <div className="heading">
          <div>
            <h1>Đón khách</h1>
            <p>Lời chào ngắn trong lúc chúng tôi chuẩn bị phòng.</p>
          </div>
        </div>
        {status === 'loading' && <div style={{ textAlign: 'center', padding: 60 }}><Spin size="large" /></div>}
        {status === 'missing' && <Result status="404" title="Không tìm thấy lượt khách này" />}
        {status === 'ready' && guest && (
          <GuestCard>
            <GuestFlow
              options={options}
              guest={guest}
              token={token}
              toast={(t) => message.open({ content: t, duration: 2.7 })}
              startStep={4}
              onGuestChange={(patch) => setGuest((g) => (g ? { ...g, ...patch } : g))}
            />
          </GuestCard>
        )}
      </div>
    </div>
  );
}
