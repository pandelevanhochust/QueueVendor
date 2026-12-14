'use client';

import { Spin, Table } from 'antd';
import { useEffect, useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { api, errorMessage } from '@/lib/api';

interface Customer {
  token: string;
  number: number;
  name: string;
  source?: string | null;
  rating?: string | null;
  feedback?: string;
}
interface AttendanceRow {
  name: string;
  action: 'in' | 'out';
  at: string;
}

const RATING_LABEL: Record<string, string> = { sad: 'Không hài lòng', neutral: 'Ổn thôi', happy: 'Sẽ quay lại' };

export function ManagerStorageModal() {
  const q = useQueue();
  const [data, setData] = useState<{ customers: Customer[]; attendance: AttendanceRow[]; checkedIn: string[] } | null>(null);

  useEffect(() => {
    (async () => {
      try {
        const r = await api('/api/manager/storage');
        if (!r.ok) throw new Error(errorMessage(r, 'Không mở được kho dữ liệu'));
        setData({ customers: r.data.customers || [], attendance: r.data.attendance || [], checkedIn: r.data.checkedIn || [] });
      } catch (e) {
        q.toast((e as Error).message);
        q.closeModal();
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <Frame
      title="Kho dữ liệu dùng chung"
      subtitle={data ? `${data.customers.length} hồ sơ khách · ${data.attendance.length} lượt chấm công` : 'Đang tải…'}
      width={760}
      onClose={q.closeModal}
    >
      {!data ? (
        <div style={{ textAlign: 'center', padding: 30 }}><Spin /></div>
      ) : (
        <>
          <h4>Khách hàng</h4>
          <Table<Customer>
            size="small"
            rowKey="token"
            pagination={false}
            scroll={{ x: true, y: 230 }}
            locale={{ emptyText: 'Chưa có dữ liệu khách hàng.' }}
            dataSource={data.customers}
            columns={[
              { title: 'Số', dataIndex: 'number', render: (n: number) => `#${n}`, width: 70 },
              { title: 'Tên', dataIndex: 'name' },
              { title: 'Nguồn', dataIndex: 'source', render: (v) => v || '—' },
              { title: 'Đánh giá', dataIndex: 'rating', render: (v) => RATING_LABEL[v as string] || '—' },
              { title: 'Góp ý', dataIndex: 'feedback', render: (v) => v || '—' },
            ]}
          />
          <h4 style={{ marginTop: 16 }}>Chấm công nhân viên</h4>
          <Table<AttendanceRow>
            size="small"
            rowKey={(_, i) => String(i)}
            pagination={false}
            scroll={{ x: true, y: 230 }}
            locale={{ emptyText: 'Chưa có lịch sử chấm công.' }}
            dataSource={data.attendance.slice().reverse()}
            columns={[
              { title: 'Nhân viên', dataIndex: 'name' },
              { title: 'Thao tác', dataIndex: 'action', render: (v: string) => (v === 'in' ? 'Vào ca' : 'Tan ca') },
              { title: 'Thời gian', dataIndex: 'at' },
            ]}
          />
          <p className="storage-current" style={{ marginTop: 12 }}>Đang trong ca: {data.checkedIn.join(', ') || 'Không có nhân viên'}</p>
        </>
      )}
    </Frame>
  );
}
