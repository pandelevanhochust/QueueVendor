'use client';

import { Button, Form, Input, Modal, Popconfirm, Table } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { api, errorMessage } from '@/lib/api';

interface StaffRow {
  id: number;
  name: string;
}

/** Manager-only: create staff logins, reset their passwords, remove them. */
export function ManagerStaffModal() {
  const q = useQueue();
  const [rows, setRows] = useState<StaffRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [resetFor, setResetFor] = useState<StaffRow | null>(null);
  const [newPassword, setNewPassword] = useState('');

  const load = useCallback(async () => {
    try {
      const r = await api('/api/manager/staff');
      if (!r.ok) throw new Error(errorMessage(r, 'Không mở được danh sách nhân viên'));
      setRows(r.data.staff || []);
    } catch (e) {
      q.toast((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [q]);

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const create = async () => {
    try {
      const r = await api('/api/manager/staff', { body: { name, password } });
      if (!r.ok) throw new Error(errorMessage(r, 'Không tạo được tài khoản'));
      q.toast(`Đã tạo tài khoản ${r.data.name}`);
      setName('');
      setPassword('');
      await load();
    } catch (e) {
      q.toast((e as Error).message);
    }
  };

  const reset = async () => {
    if (!resetFor) return;
    try {
      const r = await api(`/api/manager/staff/${resetFor.id}/password`, { body: { password: newPassword } });
      if (!r.ok) throw new Error(errorMessage(r, 'Không đổi được mật khẩu'));
      q.toast('Đã đổi mật khẩu · nhân viên cần đăng nhập lại');
      setResetFor(null);
      setNewPassword('');
    } catch (e) {
      q.toast((e as Error).message);
    }
  };

  const remove = async (row: StaffRow) => {
    try {
      const r = await api(`/api/manager/staff/${row.id}`, { method: 'DELETE' });
      if (!r.ok) throw new Error(errorMessage(r, 'Không xóa được tài khoản'));
      q.toast('Đã xóa tài khoản');
      await load();
    } catch (e) {
      q.toast((e as Error).message);
    }
  };

  return (
    <Frame title="Tài khoản nhân viên" subtitle="Nhân viên dùng tên và mật khẩu này để đăng nhập." onClose={q.closeModal}>
      <Table<StaffRow>
        size="small"
        rowKey="id"
        loading={loading}
        pagination={false}
        scroll={{ y: 230 }}
        locale={{ emptyText: 'Chưa có tài khoản nhân viên.' }}
        dataSource={rows}
        columns={[
          { title: 'Tên', dataIndex: 'name' },
          {
            title: '',
            key: 'actions',
            align: 'right',
            render: (_, row) => (
              <span style={{ whiteSpace: 'nowrap' }}>
                <Button size="small" onClick={() => setResetFor(row)} style={{ marginRight: 6 }}>Đổi mật khẩu</Button>
                <Popconfirm title={`Xóa tài khoản "${row.name}"?`} okText="Xóa" cancelText="Hủy" onConfirm={() => remove(row)}>
                  <Button size="small" danger>Xóa</Button>
                </Popconfirm>
              </span>
            ),
          },
        ]}
      />
      <h4 style={{ marginTop: 16 }}>Thêm nhân viên</h4>
      <Form layout="vertical" onFinish={() => void create()}>
        <div className="formrow">
          <Form.Item label="Tên">
            <Input value={name} onChange={(e) => setName(e.target.value)} />
          </Form.Item>
          <Form.Item label="Mật khẩu (tối thiểu 6 ký tự)">
            <Input.Password value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" />
          </Form.Item>
        </div>
        <Button type="primary" htmlType="submit" block>Tạo tài khoản</Button>
      </Form>

      <Modal
        open={!!resetFor}
        centered
        title={`Đổi mật khẩu · ${resetFor?.name ?? ''}`}
        okText="Lưu"
        cancelText="Hủy"
        onOk={() => void reset()}
        onCancel={() => { setResetFor(null); setNewPassword(''); }}
      >
        <Form layout="vertical">
          <Form.Item label="Mật khẩu mới (tối thiểu 6 ký tự)">
            <Input.Password value={newPassword} onChange={(e) => setNewPassword(e.target.value)} autoComplete="new-password" />
          </Form.Item>
        </Form>
      </Modal>
    </Frame>
  );
}
