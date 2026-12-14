'use client';

import { Button } from 'antd';
import { useEffect } from 'react';
import { Frame } from '../Frame';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';
import { useNow } from '@/lib/hooks';
import { canStartRound, elapsed } from '@/lib/queue';
import { mmss, roundEndLabel } from '@/lib/time';

const STATUS_LABEL = { done: 'Hoàn tất', 'on air': 'Đang diễn ra', remind: 'Đến giờ kiểm tra', waiting: 'Đang chờ' } as const;

export function RoundModal({ idx, time }: { idx: number; time: string }) {
  const q = useQueue();
  const auth = useAuth();
  const o = q.options[idx];
  const r = o?.slots[time];
  const running = r?.status === 'on air';
  const now = useNow(running ? 250 : null);
  const left = r ? elapsed(r, now) : 0;

  // The round was removed or moved from under this dialog.
  useEffect(() => {
    if (!r) q.closeModal();
  }, [r, q]);

  // 10 minutes are up: flip to "check on the guest".
  useEffect(() => {
    if (running && left <= 0) q.expireRound(idx, time);
  }, [running, left, idx, time, q]);

  if (!o || !r) return null;
  const ready = canStartRound(q.options, idx, time);
  const waiting = r.status === 'waiting';
  const remaining =
    r.status === 'on air' ? mmss(left) : waiting ? (ready ? '10:00' : 'Đang chờ đến lượt') : r.status === 'remind' ? 'Vui lòng kiểm tra khách' : '—';

  const showQR = () => {
    q.commit({ activeGuest: q.prepareGuestFor(idx, time) });
    q.openModal({ type: 'qr', number: r.number, name: r.name, time });
  };

  return (
    <Frame title={`${o.room} · Lựa chọn ${o.label}`} subtitle={`${time}–${roundEndLabel(time)} · Hôm nay, GMT+7`} onClose={q.closeModal}>
      <div className="statusline">
        <span>Trạng thái lượt</span>
        <b>{STATUS_LABEL[r.status]}</b>
      </div>
      <div className="detailgrid">
        <div className="detailbox"><small>Số thứ tự</small><b>#{r.number}</b></div>
        <div className="detailbox"><small>Khách hàng</small><b>{r.name}</b></div>
        <div className="detailbox"><small>Thời gian còn lại</small><b>{remaining}</b></div>
      </div>
      <div className="actions">
        {auth.manager.authenticated && waiting && (
          <Button danger onClick={() => q.openModal({ type: 'override', idx, time })}>Ghi đè giờ</Button>
        )}
        {waiting && <Button onClick={() => q.openModal({ type: 'changeTime', idx, time })}>Đổi giờ</Button>}
        {r.status !== 'done' && <Button onClick={showQR}>Hiện mã QR</Button>}
        {waiting && ready && <Button type="primary" onClick={() => q.markRound(idx, time, 'get in now')}>Mời vào ngay</Button>}
        {r.status !== 'done' && !waiting && <Button type="primary" onClick={() => q.markRound(idx, time, 'done')}>Hoàn tất</Button>}
      </div>
    </Frame>
  );
}
