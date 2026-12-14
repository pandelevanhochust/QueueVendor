'use client';

import { Button, Input } from 'antd';
import { useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { api, errorMessage } from '@/lib/api';
import { roomsOf } from '@/lib/queue';

interface DraftOption {
  label: string;
  sourceIndex: number | null;
  booked: boolean;
}
interface DraftRoom {
  name: string;
  options: DraftOption[];
}

export function ManagerRoomsModal() {
  const q = useQueue();
  const [draft, setDraft] = useState<DraftRoom[]>(() =>
    roomsOf(q.options).map((name) => ({
      name,
      options: q.options
        .map((o, sourceIndex) => ({ o, sourceIndex }))
        .filter((x) => x.o.room === name)
        .map(({ o, sourceIndex }) => ({ label: o.label, sourceIndex, booked: Object.keys(o.slots).length > 0 })),
    })),
  );
  const [busy, setBusy] = useState(false);

  const edit = (fn: (d: DraftRoom[]) => void) =>
    setDraft((cur) => {
      const next = structuredClone(cur);
      fn(next);
      return next;
    });

  const addOption = (gi: number) =>
    edit((d) => {
      const used = d[gi].options.map((o) => o.label);
      let label = String.fromCharCode(65 + d[gi].options.length);
      while (used.includes(label)) label = String.fromCharCode(label.charCodeAt(0) + 1);
      d[gi].options.push({ label, sourceIndex: null, booked: false });
    });

  const save = async () => {
    const incoming = draft.flatMap((g) => g.options.map((o) => ({ room: g.name.trim(), label: o.label.trim(), sourceIndex: o.sourceIndex })));
    setBusy(true);
    try {
      const r = await api('/api/manager/rooms', { body: { options: incoming } });
      if (!r.ok) throw new Error(errorMessage(r, 'Không lưu được cấu hình'));
      await q.syncNow();
      q.closeModal();
      q.toast('Đã cập nhật phòng và lựa chọn');
    } catch (e) {
      q.toast((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Frame title="Chỉnh sửa phòng" subtitle="Đổi tên phòng và các lựa chọn. Lịch đã đặt sẽ được giữ nguyên." onClose={q.closeModal}>
      <div className="manager-room-list">
        {draft.map((g, gi) => (
          <section className="manager-room-editor" key={gi}>
            <div style={{ marginBottom: 8 }}>
              <label style={{ fontSize: 11, color: '#68746b' }}>Tên phòng</label>
              <Input value={g.name} onChange={(e) => edit((d) => { d[gi].name = e.target.value; })} />
            </div>
            {g.options.map((o, oi) => (
              <div className="manager-option-editor" key={oi}>
                <label>Lựa chọn</label>
                <Input value={o.label} onChange={(e) => edit((d) => { d[gi].options[oi].label = e.target.value; })} />
                <Button
                  size="small"
                  disabled={o.booked}
                  title={o.booked ? 'Lựa chọn đang có lượt đã đặt' : undefined}
                  onClick={() => edit((d) => { d[gi].options.splice(oi, 1); })}
                >
                  Xóa
                </Button>
              </div>
            ))}
            <Button size="small" onClick={() => addOption(gi)}>＋ Thêm lựa chọn</Button>
          </section>
        ))}
      </div>
      <Button type="primary" block loading={busy} onClick={() => void save()}>Lưu cấu hình phòng</Button>
    </Frame>
  );
}
