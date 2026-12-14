'use client';

import { Button, QRCode } from 'antd';
import { useEffect, useRef, useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { api, errorMessage } from '@/lib/api';
import { findRoundByNumber, roundsAhead } from '@/lib/queue';

export function QRModal({ number, name, time }: { number: number; name: string; time: string }) {
  const q = useQueue();
  const [url, setUrl] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return; // React StrictMode runs effects twice in dev; create only one link
    started.current = true;
    (async () => {
      try {
        // Make the guest page point at this round (the server already has the booking).
        const found = findRoundByNumber(q.options, number);
        let g = q.activeGuest;
        if (found) {
          const o = q.options[found.idx];
          g = { number, name: found.round.name, room: o.room, label: o.label, time: found.time, minutes: roundsAhead(q.options, found.idx, found.time, Date.now()) };
          q.commit({ activeGuest: g });
        }
        const r = await api('/api/guest-link', { body: { number, name, room: g.room, label: g.label, time: g.time } });
        if (!r.ok) throw new Error(errorMessage(r, 'Không tạo được liên kết khách'));
        // Built from this site's address so the QR opens the Next.js guest page (not the API host).
        setUrl(`${window.location.origin}/guest?token=${encodeURIComponent(r.data.token)}`);
      } catch (e) {
        setError('Không tạo được mã QR. Hãy kiểm tra kết nối mạng.');
        q.toast((e as Error).message);
      }
    })();
  }, [q, number, name]);

  return (
    <Frame title="Mã QR đón khách" subtitle={`Khách số ${number} · ${name} · ${time}`} onClose={q.closeModal}>
      <div className="qrbox">
        {error ? (
          <span style={{ fontSize: 12, color: '#a33' }}>{error}</span>
        ) : (
          <QRCode value={url ?? '-'} size={220} status={url ? 'active' : 'loading'} errorLevel="M" />
        )}
      </div>
      {url && (
        <div className="qrnote">
          Liên kết riêng của khách: <a href={url} target="_blank" rel="noreferrer">{url}</a>
        </div>
      )}
      <div className="qrnote" style={{ marginBottom: 16 }}>Khách quét mã này để mở trang chào mừng riêng.</div>
      <Button
        type="primary"
        block
        onClick={() => {
          q.closeModal();
          q.setView('guest');
        }}
      >
        Xem trước màn hình khách
      </Button>
    </Frame>
  );
}
