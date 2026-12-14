'use client';

import { Tag } from 'antd';
import type { ReactNode } from 'react';

export function GuestCard({ children }: { children: ReactNode }) {
  return (
    <section className="card" style={{ maxWidth: 630, margin: 'auto' }}>
      <div className="cardhead">
        <div>
          <h2>Favori Foto · Lượt ghé thăm của bạn</h2>
          <div className="sub">Lời chào ngắn trong lúc chúng tôi chuẩn bị phòng.</div>
        </div>
        <Tag color="green" variant="filled" style={{ margin: 0 }}>Sắp đến lượt</Tag>
      </div>
      <div className="guest" style={{ padding: 28 }}>{children}</div>
    </section>
  );
}
