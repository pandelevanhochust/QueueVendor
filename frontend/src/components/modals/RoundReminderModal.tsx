'use client';

import { Button } from 'antd';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { findRoundByNumber } from '@/lib/queue';

/** Shown 2 minutes after a round ends if the next guest in that room has not been invited in. */
export function RoundReminderModal({ number }: { number: number }) {
  const q = useQueue();
  const found = findRoundByNumber(q.options, number);
  if (!found) return null;
  const o = q.options[found.idx];
  return (
    <Frame title={`Khách số ${number} đã đến lượt`} subtitle="Lượt tiếp theo đã chờ 2 phút." onClose={q.closeModal}>
      <p style={{ color: '#66736a' }}>{o.room} · Lựa chọn {o.label}</p>
      <div className="actions">
        <Button onClick={q.closeModal}>Đóng</Button>
        <Button type="primary" onClick={() => q.markRound(found.idx, found.time, 'get in now')}>Mời vào ngay</Button>
      </div>
    </Frame>
  );
}
