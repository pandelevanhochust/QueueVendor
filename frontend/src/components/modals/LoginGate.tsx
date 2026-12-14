'use client';

import { App, Button, Form, Input, Modal } from 'antd';
import { useState } from 'react';
import { useAuth } from '@/context/AuthContext';
import { ManagerPasswordForm } from './ManagerPasswordForm';

/** Blocking sign-in. Shown whenever nobody (staff or manager) is signed in, including after a session expires. */
export function LoginGate() {
  const auth = useAuth();
  const { message } = App.useApp();
  const [mode, setMode] = useState<'staff' | 'manager'>('staff');
  const [name, setName] = useState(auth.staff.name);
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const notify = (t: string) => message.open({ content: t, duration: 2.7 });
  const setup = !auth.manager.configured;

  const submit = async () => {
    if (!name.trim() || !password) {
      notify('Vui lòng nhập tên và mật khẩu');
      return;
    }
    setBusy(true);
    const err = await auth.staffLogin(name.trim(), password);
    setBusy(false);
    if (err) notify(err);
    else {
      setPassword('');
      notify(`Xin chào ${name.trim()}`);
    }
  };

  return (
    <Modal open={auth.ready && !auth.isAuthed} centered width={510} footer={null} closable={false} maskClosable={false} keyboard={false}
      title={<span className="manrope" style={{ fontSize: 18, fontWeight: 700 }}>
        {mode === 'staff' ? 'Đăng nhập nhân viên' : setup ? 'Tạo tài khoản quản lý' : 'Đăng nhập quản lý'}
      </span>}>
      {mode === 'staff' ? (
        <>
          <p className="modal-sub">
            {auth.expired ? 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.' : 'Đăng nhập bằng tài khoản do quản lý cấp để sử dụng hệ thống.'}
          </p>
          <Form layout="vertical" onFinish={() => void submit()}>
            <Form.Item label="Tên nhân viên">
              <Input value={name} onChange={(e) => setName(e.target.value)} autoComplete="username" autoFocus={!name} />
            </Form.Item>
            <Form.Item label="Mật khẩu">
              <Input.Password value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" autoFocus={!!name} />
            </Form.Item>
            <Button type="primary" htmlType="submit" block loading={busy}>Đăng nhập</Button>
          </Form>
          <p style={{ textAlign: 'center', margin: '14px 0 0' }}>
            <Button type="link" onClick={() => setMode('manager')}>{setup ? 'Thiết lập tài khoản quản lý' : 'Đăng nhập quản lý'}</Button>
          </p>
        </>
      ) : (
        <>
          <p className="modal-sub">
            {setup ? 'Đặt mật khẩu quản lý lần đầu. Mật khẩu chỉ được lưu dưới dạng mã hóa.' : 'Nhập mật khẩu quản lý để mở các công cụ quản lý.'}
          </p>
          <ManagerPasswordForm onDone={() => setMode('staff')} notify={notify} />
          <p style={{ textAlign: 'center', margin: '14px 0 0' }}>
            <Button type="link" onClick={() => setMode('staff')}>← Đăng nhập nhân viên</Button>
          </p>
        </>
      )}
    </Modal>
  );
}
