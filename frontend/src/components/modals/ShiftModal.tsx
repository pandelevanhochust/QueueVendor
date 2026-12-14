'use client';

import { Button, Form, Input } from 'antd';
import { useState } from 'react';
import { Frame } from '../Frame';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';

export function ShiftModal() {
  const q = useQueue();
  const auth = useAuth();
  const locked = auth.staff.authenticated; // staff clock in under their own account name
  const [name, setName] = useState(locked ? auth.staff.name : '');
  const [clock] = useState(() =>
    new Date().toLocaleTimeString('en-US', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' }),
  );
  return (
    <Frame title="Chấm công nhân viên" subtitle="Ghi nhận vào ca hoặc tan ca. Giờ theo GMT+7." onClose={q.closeModal}>
      <Form layout="vertical">
        <Form.Item label="Tên của bạn">
          <Input value={name} onChange={(e) => setName(e.target.value)} readOnly={locked} placeholder="Nhập tên của bạn" />
        </Form.Item>
        <Form.Item label="Giờ địa phương · GMT+7">
          <Input value={clock} disabled />
        </Form.Item>
      </Form>
      <div className="actions">
        <Button type="primary" onClick={() => void q.shiftAction(name, 'in')}>Vào ca</Button>
        <Button onClick={() => void q.shiftAction(name, 'out')}>Tan ca</Button>
      </div>
    </Frame>
  );
}
