'use client';

import { Button, Modal, Tag } from 'antd';
import { useState } from 'react';
import { useQueue } from '@/context/QueueContext';

const TASKS = ['🧹 Lau sàn', '🪴 Sắp xếp lại', '✨ Lau kính & kệ'];

export function CleaningReminder() {
  const { cleaning, setCleaning, toast } = useQueue();
  const [picked, setPicked] = useState<string[]>([]);

  const toggle = (t: string, on: boolean) => setPicked((p) => (on ? [...p, t] : p.filter((x) => x !== t)));
  const skip = () => {
    setCleaning(false);
    toast('Đã hoãn nhắc dọn dẹp 20 phút');
  };
  const done = () => {
    setCleaning(false);
    toast(picked.length ? `Đã dọn xong · ${picked.join(', ')}` : 'Đã đánh dấu dọn dẹp hoàn tất');
    setPicked([]);
  };

  return (
    <Modal open={cleaning} centered width={400} footer={null} closable={false} maskClosable={false} onCancel={skip}>
      <div className="remcard">
        <div className="pixel">🏃🏻‍♀️</div>
        <h2>Đến giờ dọn dẹp nhanh!</h2>
        <p>Đã đến lúc làm mới Favori Foto một chút.<br />Bạn và vị khách tiếp theo sẽ rất cảm ơn bạn.</p>
        <div className="checks">
          {TASKS.map((t) => (
            <Tag.CheckableTag key={t} checked={picked.includes(t)} onChange={(on) => toggle(t, on)} style={{ padding: '6px 10px' }}>
              {t}
            </Tag.CheckableTag>
          ))}
        </div>
        <div className="remactions">
          <Button onClick={skip}>Bỏ qua · 20 phút</Button>
          <Button type="primary" onClick={done}>Hoàn tất</Button>
        </div>
      </div>
    </Modal>
  );
}
