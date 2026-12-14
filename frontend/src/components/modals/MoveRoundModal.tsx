'use client';

import { Button, Form, Select } from 'antd';
import { useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { roomStartAvailable } from '@/lib/queue';
import { TIMES, nowHHmm } from '@/lib/time';

/** Staff "Đổi giờ" (free slots only) and manager "Ghi đè giờ" (may overlap another option in the room). */
export function MoveRoundModal({ idx, time, manager }: { idx: number; time: string; manager: boolean }) {
  const q = useQueue();
  const o = q.options[idx];
  const r = o?.slots[time];
  const [now] = useState(nowHHmm);
  const candidates = !o || !r
    ? []
    : manager
      ? TIMES.filter((t) => t === time || !o.slots[t])
      : TIMES.filter((t) => t >= now && roomStartAvailable(q.options, o.room, t, r));
  const [value, setValue] = useState<string | undefined>(candidates.includes(time) ? time : candidates[0]);
  if (!o || !r) return null;

  return (
    <Frame
      title={manager ? 'Ghi đè giờ lượt' : 'Đổi giờ lượt'}
      subtitle={manager ? `Khách số ${r.number} · ${o.room} · Lựa chọn ${o.label}` : `${o.room} · Lựa chọn ${o.label} · Khách số ${r.number}`}
      onClose={q.closeModal}
    >
      {manager && <p className="override-note">Quản lý có thể đặt lượt này vào thời gian đang có lượt ở lựa chọn khác cùng phòng.</p>}
      <Form layout="vertical">
        <Form.Item label="Giờ bắt đầu mới · GMT+7">
          <Select value={value} onChange={setValue} options={candidates.map((t) => ({ value: t, label: t }))} />
        </Form.Item>
      </Form>
      <Button type="primary" block onClick={() => value && q.moveRound(idx, time, value, { manager })}>
        {manager ? 'Lưu giờ ghi đè' : 'Lưu giờ mới'}
      </Button>
    </Frame>
  );
}
