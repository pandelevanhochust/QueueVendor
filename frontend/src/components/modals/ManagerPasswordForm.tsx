'use client';

import { Button, Form, Input } from 'antd';
import { useState } from 'react';
import { useAuth } from '@/context/AuthContext';

/** First-time manager password setup, or manager login. Shared by the dialog and the login screen. */
export function ManagerPasswordForm({ onDone, notify }: { onDone: () => void; notify: (t: string) => void }) {
  const auth = useAuth();
  const setup = !auth.manager.configured;
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    if (setup && password !== confirm) {
      notify('Hai mật khẩu chưa khớp');
      return;
    }
    setBusy(true);
    const err = await auth.managerAccess(setup, password);
    setBusy(false);
    if (err) {
      notify(err);
      return;
    }
    notify('Đã đăng nhập quản lý');
    onDone();
  };

  return (
    <Form layout="vertical" onFinish={() => void submit()}>
      <Form.Item label="Mật khẩu">
        <Input.Password value={password} onChange={(e) => setPassword(e.target.value)} autoComplete={setup ? 'new-password' : 'current-password'} autoFocus />
      </Form.Item>
      {setup && (
        <Form.Item label="Nhập lại mật khẩu">
          <Input.Password value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="new-password" />
        </Form.Item>
      )}
      <Button type="primary" htmlType="submit" block loading={busy}>{setup ? 'Tạo mật khẩu' : 'Đăng nhập'}</Button>
    </Form>
  );
}
